package com.bhuvan.passportreader

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONObject

class ResultActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_result)

        // Handle window insets (UI padding)
        val root = findViewById<View>(android.R.id.content)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        // ===== Retrieve data from intent =====
        val firstName = intent.getStringExtra(KEY_FIRST_NAME)
        val lastName = intent.getStringExtra(KEY_LAST_NAME)
        val gender = intent.getStringExtra(KEY_GENDER)
        val state = intent.getStringExtra(KEY_STATE)
        val nationality = intent.getStringExtra(KEY_NATIONALITY)
        val passiveAuth = intent.getStringExtra(KEY_PASSIVE_AUTH)
        val chipAuth = intent.getStringExtra(KEY_CHIP_AUTH)
        val passportNumber = intent.getStringExtra(KEY_PASSPORT_NUMBER)
        val dateOfBirth = intent.getStringExtra(KEY_DATE_OF_BIRTH)
        val expiryDate = intent.getStringExtra(KEY_EXPIRY_DATE)
        val dataSource = intent.getStringExtra(KEY_DATA_SOURCE)

        // ===== Display data on screen =====
        findViewById<TextView>(R.id.output_first_name).text = firstName
        findViewById<TextView>(R.id.output_last_name).text = lastName
        findViewById<TextView>(R.id.output_gender).text = gender
        findViewById<TextView>(R.id.output_state).text = state ?: ""
        findViewById<TextView>(R.id.output_nationality).text = nationality
        findViewById<TextView>(R.id.output_passport_number).text = passportNumber
        findViewById<TextView>(R.id.output_date_of_birth).text = dateOfBirth
        findViewById<TextView>(R.id.output_expiry_date).text = expiryDate
        findViewById<TextView>(R.id.output_passive_auth).text = passiveAuth ?: ""
        findViewById<TextView>(R.id.output_chip_auth).text = chipAuth ?: ""
        findViewById<TextView>(R.id.output_data_source).text = when (dataSource) {
            "nfc" -> getString(R.string.data_source_nfc)
            "ocr" -> getString(R.string.data_source_ocr)
            else -> dataSource ?: ""
        }

        // ===== Handle face image =====
        val photoMimeType = intent.getStringExtra(KEY_PHOTO_MIME_TYPE) ?: "image/jpeg"
        val isJp2 = photoMimeType.contains("jp2", ignoreCase = true) || photoMimeType.contains("jpeg2000", ignoreCase = true)

        val chipBitmap: Bitmap? =
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(KEY_PHOTO, Bitmap::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(KEY_PHOTO)
            }

        val displayBitmap: Bitmap? = chipBitmap ?: run {
            val path = intent.getStringExtra(KEY_CAMERA_PHOTO_PATH)
            if (path != null) BitmapFactory.decodeFile(path) else null
        }

        val photoView = findViewById<ImageView>(R.id.view_photo)
        val photoStatusView = findViewById<android.widget.TextView>(R.id.tv_photo_status)
        if (displayBitmap != null) {
            photoView.setImageBitmap(displayBitmap)
            photoStatusView.visibility = View.GONE
            savePassportPhoto(displayBitmap)
        } else if (isJp2) {
            photoView.visibility = View.GONE
            photoStatusView.text = "Face photo saved to Downloads as .jp2\n(JPEG2000 — open with a file manager)"
            photoStatusView.visibility = View.VISIBLE
        }

        // ===== Save data to JSON in Downloads =====
        savePassportJson(
            firstName, lastName, gender, state, nationality,
            passportNumber, dateOfBirth, expiryDate,
            passiveAuth, chipAuth, dataSource
        )
    }

    // ==============================
    // Save DG2 face image to Downloads
    // ==============================
    private fun savePassportPhoto(bitmap: Bitmap) {
        try {
            val resolver = contentResolver

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "passport_photo.png")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }

            val uri = resolver.insert(
                MediaStore.Files.getContentUri("external"),
                contentValues
            )

            uri?.let {
                resolver.openOutputStream(it)?.use { stream ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                }
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }


    // =================================
    // Save DG1 textual data as JSON file
    // =================================
    private fun savePassportJson(
        firstName: String?,
        lastName: String?,
        gender: String?,
        state: String?,
        nationality: String?,
        passportNumber: String?,
        dateOfBirth: String?,
        expiryDate: String?,
        passiveAuth: String?,
        chipAuth: String?,
        dataSource: String?
    ) {
        try {
            val json = JSONObject().apply {
                put("firstName", firstName)
                put("lastName", lastName)
                put("gender", gender)
                put("state", state)
                put("nationality", nationality)
                put("passportNumber", passportNumber)
                put("dateOfBirth", dateOfBirth)
                put("expiryDate", expiryDate)
                put("passiveAuth", passiveAuth)
                put("chipAuth", chipAuth)
                put("dataSource", dataSource)
            }

            val resolver = contentResolver

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "passport_data.json")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }

            val uri = resolver.insert(
                MediaStore.Files.getContentUri("external"),
                contentValues
            )

            uri?.let {
                resolver.openOutputStream(it)?.use { stream ->
                    stream.write(json.toString(4).toByteArray())
                }
            }

        } catch (e: Exception) {
            e.printStackTrace()
        }
    }


    companion object {
        const val KEY_FIRST_NAME = "firstName"
        const val KEY_LAST_NAME = "lastName"
        const val KEY_GENDER = "gender"
        const val KEY_STATE = "state"
        const val KEY_NATIONALITY = "nationality"
        const val KEY_PHOTO = "photo"
        const val KEY_PHOTO_BASE64 = "photoBase64"
        const val KEY_PASSIVE_AUTH = "passiveAuth"
        const val KEY_CHIP_AUTH = "chipAuth"
        const val KEY_PASSPORT_NUMBER = "passportNumber"
        const val KEY_DATE_OF_BIRTH = "dateOfBirth"
        const val KEY_EXPIRY_DATE = "expiryDate"
        const val KEY_DATA_SOURCE = "dataSource"
        const val KEY_CAMERA_PHOTO_PATH = "cameraPhotoPath"
        const val KEY_PHOTO_MIME_TYPE = "photoMimeType"
    }
}
