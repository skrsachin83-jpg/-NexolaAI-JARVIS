#!/usr/bin/env python3
"""
Train Nexula wake-word and owner-speaker ONNX models from Voice Training Studio ZIP.
Requires Python 3.10+, numpy, scipy, soundfile, torch, onnx.
The exported ONNX input is float32 [1, 40, 101], output is one logit,
matching OnnxWakeScorer.kt.
"""
from __future__ import annotations
import argparse, json, math, random, zipfile, shutil
from pathlib import Path
import numpy as np
import soundfile as sf
from scipy import signal
import torch
from torch import nn
from torch.utils.data import DataLoader, TensorDataset

SR, N_MELS, N_FRAMES, N_FFT, WIN, HOP = 16000, 40, 101, 512, 400, 160
random.seed(42); np.random.seed(42); torch.manual_seed(42)
DEVICE = "cuda" if torch.cuda.is_available() else "cpu"

def _sos():
    hp = signal.butter(8, 100, btype="highpass", fs=SR, output="sos")
    n50 = signal.tf2sos(*signal.iirnotch(50, 30, fs=SR))
    n60 = signal.tf2sos(*signal.iirnotch(60, 30, fs=SR))
    return np.vstack([hp, n50, n60])

SOS = _sos()

def _filter(x):
    x = np.asarray(x, dtype=np.float64)
    if len(x) == 0: return x
    zi = signal.sosfilt_zi(SOS) * x[0]
    y, _ = signal.sosfilt(SOS, x, zi=zi)
    return y

def _mel_weights():
    hz_to_mel = lambda h: 2595.0 * np.log10(1.0 + h / 700.0)
    mel_to_hz = lambda m: 700.0 * (10.0 ** (m / 2595.0) - 1.0)
    points = mel_to_hz(np.linspace(hz_to_mel(0), hz_to_mel(8000), N_MELS + 2))
    freqs = np.arange(N_FFT // 2 + 1) * (SR / N_FFT)
    weights = np.zeros((N_MELS, len(freqs)), np.float64)
    for m in range(N_MELS):
        weights[m] = np.maximum(0, np.minimum(
            (freqs - points[m]) / (points[m+1] - points[m] + 1e-9),
            (points[m+2] - freqs) / (points[m+2] - points[m+1] + 1e-9)))
    return weights

MEL = _mel_weights()
FRAME_WINDOW = np.zeros(N_FFT, np.float64)
FRAME_WINDOW[(N_FFT-WIN)//2:(N_FFT-WIN)//2+WIN] = signal.windows.hann(WIN, sym=False)

def features(audio):
    x = _filter(audio)
    if len(x) < SR: x = np.pad(x, (0, SR-len(x)))
    if len(x) > SR:
        # Pick the loudest 1-second region to centre a spoken sample.
        starts = range(0, len(x)-SR+1, SR//4)
        start = max(starts, key=lambda i: float(np.mean(x[i:i+SR]**2)))
        x = x[start:start+SR]
    frames = np.empty((N_MELS, N_FRAMES), np.float32)
    for i in range(N_FRAMES):
        lo = i * HOP - N_FFT//2
        idx = np.arange(lo, lo+N_FFT)
        # Same reflect padding used by WakeWordEngine.
        idx = np.where(idx < 0, -idx, idx)
        idx = np.where(idx >= SR, 2*(SR-1)-idx, idx)
        idx = np.clip(idx, 0, SR-1)
        spec = np.fft.rfft(x[idx] * FRAME_WINDOW)
        power = (spec.real**2 + spec.imag**2)
        frames[:, i] = np.log(np.maximum(MEL @ power, 1e-9))
    frames -= frames.mean(axis=1, keepdims=True)
    return frames.astype(np.float32)

def read_group(root, folder):
    base = root / "voice_training" / folder
    files = sorted(base.glob("*.wav"))
    if not files:
        raise RuntimeError(f"No WAV samples found in voice_training/{folder}")
    result=[]
    for p in files:
        audio, rate = sf.read(p, dtype="float32", always_2d=False)
        if audio.ndim == 2: audio = audio.mean(axis=1)
        if rate != SR:
            g = math.gcd(int(rate), SR)
            audio = signal.resample_poly(audio, SR//g, int(rate)//g)
        result.append(features(audio))
    return result

class TinyVoiceNet(nn.Module):
    def __init__(self):
        super().__init__()
        self.net = nn.Sequential(
            nn.Conv2d(1, 16, 3, padding=1), nn.BatchNorm2d(16), nn.ReLU(),
            nn.MaxPool2d(2),
            nn.Conv2d(16, 32, 3, padding=1), nn.BatchNorm2d(32), nn.ReLU(),
            nn.MaxPool2d(2),
            nn.Conv2d(32, 48, 3, padding=1), nn.BatchNorm2d(48), nn.ReLU(),
            nn.AdaptiveAvgPool2d((1, 1)), nn.Flatten(),
            nn.Dropout(0.15), nn.Linear(48, 1)
        )
    def forward(self, x):
        return self.net(x.unsqueeze(1)).squeeze(-1)

def augment(x):
    y=x.copy()
    y *= np.random.uniform(0.75, 1.25)
    y += np.random.normal(0, np.random.uniform(0.001,0.015), y.shape).astype(np.float32)
    if random.random() < 0.4:
        t=random.randrange(0, N_FRAMES-8); y[:,t:t+8]=0
    if random.random() < 0.3:
        m=random.randrange(0,N_MELS-4); y[m:m+4,:]=0
    return y

def train_model(pos, neg, out_path, label, epochs=35):
    if len(pos)<20 or len(neg)<20:
        raise RuntimeError(f"{label}: need at least 20 positive and 20 negative recordings; got {len(pos)} and {len(neg)}")
    samples = [(x,1) for x in pos] + [(x,0) for x in neg]
    # Stratify the holdout so both positive and negative classes are always represented.
    pos_items=list(pos); neg_items=list(neg)
    random.shuffle(pos_items); random.shuffle(neg_items)
    n_pos=max(2,int(len(pos_items)*0.2)); n_neg=max(2,int(len(neg_items)*0.2))
    val_items=[(x,1) for x in pos_items[:n_pos]]+[(x,0) for x in neg_items[:n_neg]]
    train_items=[(x,1) for x in pos_items[n_pos:]]+[(x,0) for x in neg_items[n_neg:]]
    random.shuffle(train_items); random.shuffle(val_items)
    train_x=np.stack([x for x,_ in train_items]); train_y=np.array([y for _,y in train_items],np.float32)
    val_x=np.stack([x for x,_ in val_items]); val_y=np.array([y for _,y in val_items],np.float32)
    tx=[]; ty=[]
    for x,y in zip(train_x,train_y):
        tx.append(x); ty.append(y)
        for _ in range(5):
            tx.append(augment(x)); ty.append(y)
    ds=TensorDataset(torch.tensor(np.stack(tx)),torch.tensor(np.array(ty)))
    loader=DataLoader(ds,batch_size=16,shuffle=True)
    model=TinyVoiceNet().to(DEVICE)
    opt=torch.optim.AdamW(model.parameters(),lr=8e-4,weight_decay=1e-3)
    loss_fn=nn.BCEWithLogitsLoss()
    for epoch in range(epochs):
        model.train()
        for bx,by in loader:
            bx,by=bx.to(DEVICE),by.to(DEVICE)
            opt.zero_grad(); loss=loss_fn(model(bx),by); loss.backward(); opt.step()
    model.eval()
    with torch.no_grad():
        logits=model(torch.tensor(val_x).to(DEVICE)).cpu().numpy().reshape(-1)
        probs=1/(1+np.exp(-logits))
        candidates=np.linspace(0.10,0.95,18)
        scored=[]
        for threshold in candidates:
            pred=probs>=threshold
            tp=float(((pred==1)&(val_y==1)).sum())
            tn=float(((pred==0)&(val_y==0)).sum())
            fp=float(((pred==1)&(val_y==0)).sum())
            fn=float(((pred==0)&(val_y==1)).sum())
            tpr=tp/max(1.0,tp+fn); tnr=tn/max(1.0,tn+fp)
            scored.append((0.5*(tpr+tnr),float(threshold),tpr,tnr,fp/max(1.0,fp+tn)))
        balanced, chosen, tpr, tnr, fpr=max(scored,key=lambda row:row[0])
        pred=probs>=chosen
        accuracy=float((pred==val_y).mean())
    out_path.parent.mkdir(parents=True,exist_ok=True)
    torch.onnx.export(model.cpu(),torch.zeros(1,N_MELS,N_FRAMES),str(out_path),
        input_names=["mel"],output_names=["logit"],opset_version=17,
        dynamic_axes=None)
    import onnx
    exported=onnx.load(str(out_path))
    onnx.checker.check_model(exported)
    input_dims=[d.dim_value for d in exported.graph.input[0].type.tensor_type.shape.dim]
    if len(input_dims)!=3 or input_dims[1:]!=[N_MELS,N_FRAMES]:
        raise RuntimeError(f"{label}: exported ONNX input shape is {input_dims}, expected [1,{N_MELS},{N_FRAMES}]")
    return {"samples_positive":len(pos),"samples_negative":len(neg),
            "validation_samples":len(val_y),"validation_accuracy":round(accuracy,4),
            "balanced_accuracy":round(balanced,4),"threshold":round(chosen,3),
            "validation_true_positive_rate":round(tpr,4),
            "validation_true_negative_rate":round(tnr,4),
            "validation_false_positive_rate":round(fpr,4),
            "warning":"Small personal datasets can overfit; validate with fresh voices/noise before deployment."}

def main():
    ap=argparse.ArgumentParser()
    ap.add_argument("--dataset",required=True,help="Voice Training Studio ZIP or extracted folder")
    ap.add_argument("--out",default="trained_models")
    ap.add_argument("--epochs",type=int,default=35)
    ap.add_argument("--install-assets",action="store_true",
                    help="Explicitly copy trained ONNX/JSON files into app/src/main/assets (overwrites matching model assets)")
    args=ap.parse_args()
    work=Path(args.dataset)
    if work.is_file():
        extracted=Path(".voice_dataset_extracted")
        extracted.mkdir(exist_ok=True)
        with zipfile.ZipFile(work) as z:
            base=extracted.resolve()
            for member in z.infolist():
                target=(extracted/member.filename).resolve()
                if target != base and base not in target.parents:
                    raise RuntimeError("Unsafe ZIP path: " + member.filename)
            z.extractall(extracted)
        root=extracted
    else: root=work
    # The ZIP stores paths under voice_training/...
    wake_pos=read_group(root,"wake_positive")
    wake_neg=read_group(root,"wake_negative")
    owner_pos=read_group(root,"owner_positive")
    owner_neg=read_group(root,"owner_negative")
    out=Path(args.out); out.mkdir(parents=True,exist_ok=True)
    report={}
    report["wake"]=train_model(wake_pos,wake_neg,out/"wake.onnx","wake",args.epochs)
    report["owner"]=train_model(owner_pos,owner_neg,out/"owner.onnx","owner",args.epochs)
    (out/"training_report.json").write_text(json.dumps(report,indent=2))
    (out/"wake.json").write_text(json.dumps({
        "phrase":"Nexula","threshold":report["wake"]["threshold"],"sample_rate":SR,"audio_window_samples":SR,
        "n_mels":N_MELS,"n_fft":N_FFT,"hop_length":HOP,"win_length":WIN,
        "window_frames":100,"model_size":"personal-tiny-cnn",
        "training_report":"training_report.json"},indent=2))
    (out/"owner.json").write_text(json.dumps({
        "threshold":report["owner"]["threshold"],"sample_rate":SR,"n_mels":N_MELS,"n_fft":N_FFT,
        "hop_length":HOP,"win_length":WIN,"model":"owner.onnx",
        "warning":"Not suitable as sole authentication for financial, account, or other high-risk actions."},indent=2))
    if args.install_assets:
        assets=Path("app/src/main/assets")
        assets.mkdir(parents=True,exist_ok=True)
        for name in ("wake.onnx","owner.onnx","wake.json","owner.json"):
            shutil.copy2(out/name,assets/name)
        print("Trained models copied to app/src/main/assets. Review and test before release.")
    print(json.dumps(report,indent=2))
    print(f"Models written to {out.resolve()}")
if __name__=="__main__": main()
