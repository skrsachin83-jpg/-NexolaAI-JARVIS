# Nexula voice model training

This folder contains a reproducible, offline training pipeline for the personal wake-word model and an experimental owner-vs-other-speaker classifier.

## 1. Record the data in the Android Voice Training Studio

Record all four groups, then use **EXPORT VOICE DATASET (.ZIP)**:

- `wake_positive`: 20 recordings; the owner says only **“Nexula”**.
- `wake_negative`: 20 recordings of ordinary speech that does **not** contain “Nexula”.
- `owner_positive`: 20 recordings of the owner's voice.
- `owner_negative`: 20 recordings from a different adult speaker.

Keep the phone 15–25 cm from the mouth, use a quiet room, speak naturally, and avoid clipping. The Studio rejects near-silent and heavily clipped recordings. Record each category until all 20/20/20/20 samples are saved. The ZIP remains under the user's control; the app does not upload it.

## 2. Train on a computer or Google Colab

For phone users, open [Nexula_Voice_Training_Colab.ipynb](Nexula_Voice_Training_Colab.ipynb) in Google Colab, run the cells in order, and upload the exported ZIP when prompted. The notebook downloads a ZIP containing the trained models and validation report.

Python 3.10+ is required. Extract the repository and run:

```bash
python -m venv .venv
source .venv/bin/activate
pip install -r ml-training/requirements.txt
python ml-training/train_voice_models.py --dataset /path/to/Nexula-Voice-Training-Dataset.zip --out trained_models
# Only after reviewing the report and choosing to replace the app models:
python ml-training/train_voice_models.py --dataset /path/to/Nexula-Voice-Training-Dataset.zip --out trained_models --install-assets
```

On Windows, activate with `.venv\\Scripts\\activate`. The script exports:
- `trained_models/wake.onnx` — wake-word logit model.
- `trained_models/owner.onnx` — experimental owner-vs-other-speaker logit model.
- `trained_models/wake.json`, `owner.json`, and `training_report.json`.

The model input contract is float32 `[1,40,101]`, with one output logit, matching the Android `OnnxWakeScorer` tensor contract. The training script approximates the Android log-mel/filter pipeline and should be validated against fresh recordings before deployment.

## 3. Important safety and quality limits

This is a starter personal fine-tuning pipeline, not a certified biometric system. Twenty owner and twenty other-speaker recordings are still a small dataset and can overfit. Do not use voice matching as the only factor for payments, unlocking accounts, or other sensitive actions. Keep explicit user confirmation and Android permissions.

The Studio's ZIP is training data, **not a trained model**. The current app continues to use its bundled ONNX assets until a separately trained and validated model is installed. No model is automatically deployed by this script.
