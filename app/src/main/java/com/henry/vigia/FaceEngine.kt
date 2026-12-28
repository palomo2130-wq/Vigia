package com.henry.vigia

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.Face
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.android.gms.tasks.Tasks
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.sqrt

/**
 * Motor 100% local: ML Kit detecta y alinea el rostro (ojos),
 * MobileFaceNet convierte el rostro en un vector de 128 floats,
 * y comparamos por similitud de coseno. Nada sale del dispositivo.
 */
class FaceEngine(context: Context) : AutoCloseable {

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
            .setMinFaceSize(0.15f)
            .build()
    )

    private val interpreter: Interpreter = Interpreter(loadModel(context), Interpreter.Options().apply {
        setNumThreads(2)
    })

    data class Recognized(val name: String?, val contact: String?, val box: android.graphics.Rect)

    fun detectAndEmbed(imageProxy: ImageProxy, onResult: (List<FaceSample>) -> Unit) {
        val mediaImage = imageProxy.image ?: return onResult(emptyList())
        val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        detector.process(image)
            .addOnSuccessListener { faces ->
                val samples = faces.mapNotNull { face -> embedFromFace(imageProxy, face, imageProxy.imageInfo.rotationDegrees) }
                onResult(samples)
            }
            .addOnFailureListener { onResult(emptyList()) }
    }

    /** Llamar siempre desde un hilo de fondo (Dispatchers.Default/IO). */
    fun embedFromBitmap(bitmap: Bitmap): FloatArray? {
        val faces = Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0)))
        val face = faces.maxByOrNull { it.boundingBox.width().toLong() * it.boundingBox.height() } ?: return null
        return embedAligned(bitmap, face)
    }

    private fun embedFromFace(proxy: ImageProxy, face: Face, rotation: Int): FaceSample? {
        val bitmap = proxy.toBitmap() ?: return null
        val rotated = rotate(bitmap, rotation)
        return embedAligned(rotated, face)?.let { FaceSample(it, face.boundingBox) }
    }

    data class FaceSample(val embedding: FloatArray, val box: android.graphics.Rect)

    private fun embedAligned(source: Bitmap, face: Face): FloatArray? {
        val lm = face.allLandmarks
        val leftEye = lm.find { it.landmarkType == com.google.mlkit.vision.face.FaceLandmark.LEFT_EYE }?.position
        val rightEye = lm.find { it.landmarkType == com.google.mlkit.vision.face.FaceLandmark.RIGHT_EYE }?.position
        val aligned = if (leftEye != null && rightEye != null) {
            alignFace(source, leftEye.x, leftEye.y, rightEye.x, rightEye.y)
        } else {
            val b = face.boundingBox
            Bitmap.createBitmap(source, b.left, b.top, b.width().coerceAtMost(source.width - b.left), b.height().coerceAtMost(source.height - b.top))
        }
        val input = ByteBuffer.allocateDirect(112 * 112 * 3).order(ByteOrder.nativeOrder())
        val pixels = IntArray(112 * 112)
        aligned.getPixels(pixels, 0, 112, 0, 0, 112, 112)
        for (p in pixels) {
            input.put(((p shr 16) and 0xFF).toByte())
            input.put(((p shr 8) and 0xFF).toByte())
            input.put((p and 0xFF).toByte())
        }
        input.rewind()
        val out = Array(1) { FloatArray(128) }
        interpreter.run(input, out)
        return normalize(out[0])
    }

    /** Alinea los ojos a posiciones fijas y recorta 112x112 (estilo ArcFace/MobileFaceNet). */
    private fun alignFace(src: Bitmap, lx: Float, ly: Float, rx: Float, ry: Float): Bitmap {
        val angle = Math.toDegrees(kotlin.math.atan2((ry - ly).toDouble(), (rx - lx).toDouble())).toFloat()
        val midX = (lx + rx) / 2f
        val midY = (ly + ry) / 2f
        val eyeDist = kotlin.math.hypot(rx - lx, ry - ly)
        val targetEyeDist = 112f * 0.42f
        val scale = targetEyeDist / eyeDist.coerceAtLeast(1f)
        val tx = 112f * 0.5f - midX * scale
        val ty = 112f * 0.38f - midY * scale
        val m = Matrix()
        m.postRotate(-angle)
        m.postScale(scale, scale)
        m.postTranslate(tx, ty)
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun rotate(bmp: Bitmap, degrees: Int): Bitmap =
        if (degrees == 0) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

    override fun close() {
        detector.close()
        interpreter.close()
    }

    companion object {
        private fun loadModel(context: Context): MappedByteBuffer {
            context.assets.openFd("mobile_face_net.tflite").use { fd ->
                FileInputStream(fd.fileDescriptor).use { stream ->
                    return stream.channel.map(FileChannel.MapMode.READ_ONLY, fd.startOffset, fd.declaredLength)
                }
            }
        }
        fun normalize(v: FloatArray): FloatArray {
            var s = 0f; for (x in v) s += x * x
            val n = sqrt(s.toDouble()).toFloat().coerceAtLeast(1e-6f)
            return FloatArray(v.size) { v[it] / n }
        }
        fun cosine(a: FloatArray, b: FloatArray): Float {
            var s = 0f; for (i in a.indices) s += a[i] * b[i]
            return s
        }
    }
}

