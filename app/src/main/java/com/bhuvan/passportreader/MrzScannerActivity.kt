package com.bhuvan.passportreader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MrzScannerActivity : AppCompatActivity() {

    private lateinit var cameraExecutor: ExecutorService
    private var lastAnalysisTime = 0L
    private var resultReturned = false
    private var lastPassportNumber = ""
    private var consecutiveMatches = 0
    private val requiredMatches = 3

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mrz_scanner)

        cameraExecutor = Executors.newSingleThreadExecutor()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.CAMERA), 100)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int, permissions: Array<out String>, grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            finish()
        }
    }

    private fun startCamera() {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(findViewById<PreviewView>(R.id.previewView).surfaceProvider)
            }

            val imageAnalysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
                .also {
                    it.setAnalyzer(cameraExecutor) { imageProxy ->
                        analyzeFrame(imageProxy)
                    }
                }

            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    this,
                    CameraSelector.DEFAULT_BACK_CAMERA,
                    preview,
                    imageAnalysis
                )
            } catch (e: Exception) {
                Log.e(TAG, "Camera bind failed", e)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyzeFrame(imageProxy: ImageProxy) {
        val now = System.currentTimeMillis()
        if (now - lastAnalysisTime < 800 || resultReturned) {
            imageProxy.close()
            return
        }
        lastAnalysisTime = now

        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }

        val inputImage = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            .process(inputImage)
            .addOnSuccessListener { visionText ->
                if (!resultReturned) {
                    Log.d(TAG, "OCR: ${visionText.text}")
                    val mrzLines = extractMrzLines(visionText.text)
                    Log.d(TAG, "MRZ lines found: ${mrzLines.size}")
                    if (mrzLines.size >= 2) {
                        val mrz = parseMrz(
                            mrzLines[mrzLines.size - 2],
                            mrzLines[mrzLines.size - 1]
                        )
                        if (mrz.passportNumber == lastPassportNumber) {
                            consecutiveMatches++
                        } else {
                            lastPassportNumber = mrz.passportNumber
                            consecutiveMatches = 1
                        }
                        val progress = consecutiveMatches.coerceAtMost(requiredMatches)
                        runOnUiThread {
                            findViewById<TextView>(R.id.tv_scanning).text =
                                "Reading… ($progress/$requiredMatches)"
                        }
                        if (consecutiveMatches >= requiredMatches) {
                            runOnUiThread {
                                findViewById<TextView>(R.id.tv_scanning).text = "MRZ confirmed!"
                            }
                            returnResult(mrz)
                        }
                    } else {
                        consecutiveMatches = 0
                        lastPassportNumber = ""
                    }
                }
            }
            .addOnFailureListener { e ->
                Log.e(TAG, "OCR failed", e)
            }
            .addOnCompleteListener {
                imageProxy.close()
            }
    }

    private fun extractMrzLines(text: String): List<String> {
        val lines = text.split("\n").map { it.replace(" ", "") }
        return lines.filter { line ->
            line.contains("<") &&
            line.length >= 30 &&
            line.count { it == '<' } >= 3
        }
    }

    private fun cleanDigits(s: String): String =
        s.replace('O', '0').replace('o', '0').replace('I', '1').replace('l', '1')

    private fun parseMrz(line1: String, line2: String): MrzData {
        val passportNumber = line2.substring(0, 9).replace("<", "")
        val dob = cleanDigits(line2.substring(13, 19))
        val expiry = cleanDigits(line2.substring(21, 27))
        val nationality = if (line2.length >= 13) line2.substring(10, 13).replace("<", "") else ""
        val gender = if (line2.length > 20) line2[20].toString() else ""

        val nameField = if (line1.length > 5) line1.substring(5) else ""
        val nameParts = nameField.split("<<")
        val lastName = nameParts.getOrElse(0) { "" }.replace("<", " ").trim()
        val firstName = nameParts.getOrElse(1) { "" }.replace("<", " ").trim()

        return MrzData(passportNumber, dob, expiry, firstName, lastName, gender, nationality)
    }

    // isBirthDate=true  → year > 30 means 19XX (e.g. born 1975), else 20XX
    // isBirthDate=false → always 20XX (no passport expires in the 1900s)
    private fun formatMrzDate(mrzDate: String, isBirthDate: Boolean): String {
        return try {
            val yearStr = mrzDate.substring(0, 2)   // keep as "01", not int 1
            val yearInt = yearStr.toInt()
            val month = mrzDate.substring(2, 4)
            val day = mrzDate.substring(4, 6)
            val fullYear = if (isBirthDate && yearInt > 30) "19$yearStr" else "20$yearStr"
            "$fullYear-$month-$day"
        } catch (e: Exception) {
            mrzDate
        }
    }

    private fun returnResult(mrz: MrzData) {
        resultReturned = true
        val intent = Intent().apply {
            putExtra(EXTRA_PASSPORT_NUMBER, mrz.passportNumber)
            putExtra(EXTRA_DATE_OF_BIRTH, formatMrzDate(mrz.dateOfBirth, isBirthDate = true))
            putExtra(EXTRA_EXPIRY_DATE, formatMrzDate(mrz.expiryDate, isBirthDate = false))
            putExtra(EXTRA_FIRST_NAME, mrz.firstName)
            putExtra(EXTRA_LAST_NAME, mrz.lastName)
            putExtra(EXTRA_GENDER, mrz.gender)
            putExtra(EXTRA_NATIONALITY, mrz.nationality)
        }
        runOnUiThread {
            setResult(RESULT_OK, intent)
            finish()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        cameraExecutor.shutdown()
    }

    data class MrzData(
        val passportNumber: String,
        val dateOfBirth: String,
        val expiryDate: String,
        val firstName: String,
        val lastName: String,
        val gender: String,
        val nationality: String
    )

    companion object {
        private const val TAG = "MrzScanner"
        const val EXTRA_PASSPORT_NUMBER = "passportNumber"
        const val EXTRA_DATE_OF_BIRTH = "dateOfBirth"
        const val EXTRA_EXPIRY_DATE = "expiryDate"
        const val EXTRA_FIRST_NAME = "firstName"
        const val EXTRA_LAST_NAME = "lastName"
        const val EXTRA_GENDER = "gender"
        const val EXTRA_NATIONALITY = "nationality"
    }
}
