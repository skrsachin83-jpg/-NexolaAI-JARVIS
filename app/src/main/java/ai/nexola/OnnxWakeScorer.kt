package ai.nexola

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import java.nio.FloatBuffer

/**
 * Runs the exported heed model (wake.onnx).
 * Input  "mel"   : float32 [batch, 40, 101]   (log-mel + CMN)
 * Output "logit" : float32 [batch]
 * Names are read from the model itself, so a renamed export still works.
 */
class OnnxWakeScorer(modelBytes: ByteArray) : WakeScorer {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val options: OrtSession.SessionOptions = OrtSession.SessionOptions()
    private val session: OrtSession
    private val inputName: String
    private val shape = longArrayOf(1L, WakeDsp.N_MELS.toLong(), WakeDsp.N_FRAMES.toLong())

    init {
        options.setIntraOpNumThreads(1)
        session = env.createSession(modelBytes, options)
        inputName = session.inputNames.iterator().next()

        // Fail loudly if the model does not expect [*, 40, 101].
        val info = session.inputInfo[inputName]?.info
        if (info is TensorInfo) {
            val dims = info.shape
            if (dims.size != 3 || dims[1] != WakeDsp.N_MELS.toLong() || dims[2] != WakeDsp.N_FRAMES.toLong()) {
                val got = dims.joinToString(",")
                session.close()
                throw IllegalStateException(
                    "Model input shape [" + got + "] expected [batch,40,101]. Re-export the model."
                )
            }
        }
    }

    override fun logit(mel: FloatArray): Float {
        val tensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(mel), shape)
        try {
            val result = session.run(mapOf(inputName to tensor))
            try {
                val out = result.get(0) as OnnxTensor
                return out.floatBuffer.get(0)
            } finally {
                result.close()
            }
        } finally {
            tensor.close()
        }
    }

    override fun close() {
        try {
            session.close()
        } catch (ignored: Exception) {
        }
        try {
            options.close()
        } catch (ignored: Exception) {
        }
    }
}
