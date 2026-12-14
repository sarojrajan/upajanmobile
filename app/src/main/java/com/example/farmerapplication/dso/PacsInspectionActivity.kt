package com.example.farmerapplication.dso

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.location.LocationManager
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Base64
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.location.LocationManagerCompat
import androidx.core.view.isVisible
import com.example.farmerapplication.R
import com.example.farmerapplication.api.RetrofitClient
import com.example.farmerapplication.models.DsoMspCenter
import com.example.farmerapplication.models.DsoMspCenterResponse
import com.example.farmerapplication.models.PacsInspectionRequest
import com.example.farmerapplication.models.PacsInspectionResponse
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.gson.Gson
import retrofit2.Call
import retrofit2.Callback
import retrofit2.Response
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors

/** Everything collected on this screen. */
data class PacsInspectionData(
    val mspId: String,
    val mspName: String,
    val weighingMachineAvailable: Boolean,
    val weighingMachineImage: Uri?,
    val isCalibrated: Boolean?,
    val lastCalibrationDate: String?,
    val calibrationValidTill: String?,
    val bagQuantity: Int,
    val bagQuality: String,
    val posMachineWorking: Boolean,
    val posMachineImage: Uri?,
    val moistureMeterWorking: Boolean,
    val moistureMeterImage: Uri?,
    val onlineQuantityQntls: Double,
    val quantityInPacsQntls: Double,
    val cctvInstalled: Boolean,
    val cctvImage: Uri?
)

class PacsInspectionActivity : ComponentActivity() {

    companion object {
        private const val KEY_PENDING_SLOT = "pending_slot"
        private const val KEY_PENDING_URI = "pending_uri"
        private const val KEY_CAPTURED_PREFIX = "captured_"
        private const val KEY_SELECTED_MSP = "selected_msp"
        private const val MAX_IMAGE_SIDE = 1280
        private const val JPEG_QUALITY = 75
    }

    private enum class Slot {
        WEIGHING_MACHINE, POS_MACHINE, MOISTURE_METER, CCTV
    }

    private class CaptureViews(val container: View, val button: Button, val preview: ImageView)

    private val captureViews = mutableMapOf<Slot, CaptureViews>()
    private val capturedImages = mutableMapOf<Slot, Uri>()
    private var pendingSlot: Slot? = null
    private var pendingUri: Uri? = null

    // Session (saved by DSOLoginActivity)
    private var districtId = 0
    private var dsoMobile = ""

    // MSP centres
    private var mspCentres: List<DsoMspCenter> = emptyList()
    private var selectedMspId: Long? = null
    private var mspCall: Call<DsoMspCenterResponse>? = null

    // Submission
    private var isSubmitting = false
    private var submitCall: Call<PacsInspectionResponse>? = null
    private var submitButtonText: CharSequence = ""
    private var locationCancellation: CancellationTokenSource? = null
    private val ioExecutor = Executors.newSingleThreadExecutor()

    // Views
    private lateinit var spnMspCentre: Spinner
    private lateinit var txtMspStatus: TextView
    private lateinit var rgWeighingMachine: RadioGroup
    private lateinit var layoutCalibrationCard: View
    private lateinit var rgCalibrated: RadioGroup
    private lateinit var layoutCalibrationDetails: View
    private lateinit var edtLastCalibrationDate: EditText
    private lateinit var edtCalibrationDueDate: EditText
    private lateinit var edtBagQuantity: EditText
    private lateinit var txtOnlineQuantity: TextView
    private lateinit var edtQuantityInPacs: EditText
    private val onlineQuantityQntls = 1200.0
    private lateinit var rgBagQuality: RadioGroup
    private lateinit var rgPosMachine: RadioGroup
    private lateinit var rgMoistureMeter: RadioGroup
    private lateinit var rgCctv: RadioGroup
    private lateinit var btnSubmit: Button

    // ---------- Activity result launchers ----------

    private val takePictureLauncher =
        registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
            val slot = pendingSlot
            val uri = pendingUri
            pendingSlot = null
            pendingUri = null
            if (slot == null || uri == null) return@registerForActivityResult

            if (success) {
                // Remove the previous photo of this slot (retake)
                capturedImages[slot]?.let { old -> deleteImage(old) }
                capturedImages[slot] = uri
                showPreview(slot, uri)
            } else {
                deleteImage(uri)
            }
        }

    private val cameraPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val slot = pendingSlot
            if (granted && slot != null) {
                launchCamera(slot)
            } else {
                pendingSlot = null
                toast("Camera permission is required to capture images")
            }
        }

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            if (result.values.any { it }) {
                onSubmit() // continue the submission
            } else {
                showSettingsDialog(
                    "Location permission is required to submit the inspection.",
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", packageName, null)
                    )
                )
            }
        }

    // ---------- Lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.pacs_inspection)


        // Under Development Alert
        AlertDialog.Builder(this)
            .setTitle("Under Development")
            .setMessage("This feature is currently under development. Please try again later.")
            .setCancelable(false)
            .setPositiveButton("Back") { dialog, _ ->
                dialog.dismiss()
                finish() // Return to previous page
            }
            .show()

        return


        val prefs = getSharedPreferences("dso_prefs", MODE_PRIVATE)
        districtId = prefs.getInt("user_id", 0)
        dsoMobile = prefs.getString("mobile_no", null).orEmpty()

        bindViews()
        restoreState(savedInstanceState)

        setupYesNoSections()
        setupCalibration()
        setupMspDropdown()

        captureViews.forEach { (slot, views) ->
            views.button.setOnClickListener { startCapture(slot) }
            views.preview.setOnClickListener { startCapture(slot) } // tap preview to retake
        }

        btnSubmit.setOnClickListener { onSubmit() }

        setupBackPressHandler()
        loadMspCentres()
    }

    override fun onDestroy() {
        mspCall?.cancel()
        submitCall?.cancel()
        locationCancellation?.cancel()
        ioExecutor.shutdown()
        super.onDestroy()
    }

    // ---------- Back press: confirm before discarding entered data ----------

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isSubmitting -> toast("Please wait, submitting inspection")
                    hasUnsavedInput() -> showDiscardConfirmation()
                    else -> finish()
                }
            }
        })
    }

    private fun hasUnsavedInput(): Boolean {
        val groups = listOf(rgWeighingMachine, rgBagQuality, rgPosMachine, rgMoistureMeter, rgCctv)
        return capturedImages.isNotEmpty() ||
                groups.any { it.checkedRadioButtonId != -1 } ||
                !edtBagQuantity.text.isNullOrBlank() ||
                !edtQuantityInPacs.text.isNullOrBlank()
    }

    private fun showDiscardConfirmation() {
        AlertDialog.Builder(this)
            .setTitle("Discard inspection?")
            .setMessage("The details and photos you entered will be lost.")
            .setNegativeButton("Stay", null)
            .setPositiveButton("Discard") { _, _ ->
                deleteAllImages()
                finish()
            }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingSlot?.let { outState.putString(KEY_PENDING_SLOT, it.name) }
        pendingUri?.let { outState.putString(KEY_PENDING_URI, it.toString()) }
        selectedMspId?.let { outState.putLong(KEY_SELECTED_MSP, it) }
        capturedImages.forEach { (slot, uri) ->
            outState.putString(KEY_CAPTURED_PREFIX + slot.name, uri.toString())
        }
    }

    private fun restoreState(state: Bundle?) {
        state ?: return
        pendingSlot = state.getString(KEY_PENDING_SLOT)?.let { Slot.valueOf(it) }
        pendingUri = state.getString(KEY_PENDING_URI)?.let { Uri.parse(it) }
        if (state.containsKey(KEY_SELECTED_MSP)) selectedMspId = state.getLong(KEY_SELECTED_MSP)
        Slot.values().forEach { slot ->
            state.getString(KEY_CAPTURED_PREFIX + slot.name)?.let { uriStr ->
                val uri = Uri.parse(uriStr)
                capturedImages[slot] = uri
                showPreview(slot, uri)
            }
        }
    }

    // ---------- View binding ----------

    private fun bindViews() {
        spnMspCentre = findViewById(R.id.spnMspCentre)
        txtMspStatus = findViewById(R.id.txtMspStatus)
        rgWeighingMachine = findViewById(R.id.rgWeighingMachine)
        layoutCalibrationCard = findViewById(R.id.layoutCalibrationCard)
        rgCalibrated = findViewById(R.id.rgCalibrated)
        layoutCalibrationDetails = findViewById(R.id.layoutCalibrationDetails)
        edtLastCalibrationDate = findViewById(R.id.edtLastCalibrationDate)
        edtCalibrationDueDate = findViewById(R.id.edtCalibrationDueDate)
        edtBagQuantity = findViewById(R.id.edtBagQuantity)
        txtOnlineQuantity = findViewById(R.id.txtOnlineQuantity)
        edtQuantityInPacs = findViewById(R.id.edtQuantityInPacs)
        txtOnlineQuantity.text = String.format(Locale.US, "%.2f Qntls", onlineQuantityQntls)
        rgBagQuality = findViewById(R.id.rgBagQuality)
        rgPosMachine = findViewById(R.id.rgPosMachine)
        rgMoistureMeter = findViewById(R.id.rgMoistureMeter)
        rgCctv = findViewById(R.id.rgCctv)
        btnSubmit = findViewById(R.id.btnSubmitInspection)
        submitButtonText = btnSubmit.text

        captureViews[Slot.WEIGHING_MACHINE] = CaptureViews(
            findViewById(R.id.layoutWeighingCapture),
            findViewById(R.id.btnCaptureWeighing),
            findViewById(R.id.imgWeighingPreview)
        )
        captureViews[Slot.POS_MACHINE] = CaptureViews(
            findViewById(R.id.layoutPosCapture),
            findViewById(R.id.btnCapturePos),
            findViewById(R.id.imgPosPreview)
        )
        captureViews[Slot.MOISTURE_METER] = CaptureViews(
            findViewById(R.id.layoutMoistureCapture),
            findViewById(R.id.btnCaptureMoisture),
            findViewById(R.id.imgMoisturePreview)
        )
        captureViews[Slot.CCTV] = CaptureViews(
            findViewById(R.id.layoutCctvCapture),
            findViewById(R.id.btnCaptureCctv),
            findViewById(R.id.imgCctvPreview)
        )
    }

    // ---------- MSP Centre dropdown ----------

    private fun setupMspDropdown() {
        spnMspCentre.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                // Position 0 is the "Select MSP Centre" placeholder
                selectedMspId = mspCentres.getOrNull(position - 1)?.id
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
        // Visible only while loading or after a failure; tap to retry
        txtMspStatus.setOnClickListener {
            if (mspCentres.isEmpty()) loadMspCentres()
        }
    }

    private fun loadMspCentres() {
        if (districtId <= 0) {
            showMspStatus("Session not found. Please log in again.")
            return
        }
        mspCall?.cancel()
        showMspStatus("Loading MSP centres...")

        mspCall = RetrofitClient.apiService.getDsoMspCenters(districtId).also { call ->
            call.enqueue(object : Callback<DsoMspCenterResponse> {
                override fun onResponse(
                    call: Call<DsoMspCenterResponse>,
                    response: Response<DsoMspCenterResponse>
                ) {
                    // The API returns repeated rows, so keep one per ID
                    val list = response.body()?.data.orEmpty()
                        .filter { !it.name.isNullOrBlank() }
                        .distinctBy { it.id }

                    if (response.isSuccessful && list.isNotEmpty()) {
                        showMspCentres(list)
                    } else {
                        showMspStatus("No MSP centres found. Tap to retry.")
                    }
                }

                override fun onFailure(call: Call<DsoMspCenterResponse>, t: Throwable) {
                    if (!call.isCanceled) showMspStatus("Could not load MSP centres. Tap to retry.")
                }
            })
        }
    }

    private fun showMspCentres(list: List<DsoMspCenter>) {
        mspCentres = list
        txtMspStatus.isVisible = false

        val items = listOf("Select MSP Centre") + list.map { it.name.orEmpty() }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)

        val previous = list.indexOfFirst { it.id == selectedMspId }
        spnMspCentre.adapter = adapter
        spnMspCentre.setSelection(previous + 1) // 0 when nothing was selected
    }

    private fun showMspStatus(message: String) {
        txtMspStatus.text = message
        txtMspStatus.isVisible = true
    }

    // ---------- Yes / No sections ----------

    private fun setupYesNoSections() {
        rgWeighingMachine.setOnCheckedChangeListener { _, checkedId ->
            val yes = checkedId == R.id.rbWeighingYes
            setCaptureVisible(Slot.WEIGHING_MACHINE, yes)
            layoutCalibrationCard.isVisible = yes
            if (!yes) rgCalibrated.clearCheck() // also hides calibration details
        }
        bindYesNo(rgPosMachine, R.id.rbPosYes, Slot.POS_MACHINE)
        bindYesNo(rgMoistureMeter, R.id.rbMoistureYes, Slot.MOISTURE_METER)
        bindYesNo(rgCctv, R.id.rbCctvYes, Slot.CCTV)
    }

    private fun bindYesNo(group: RadioGroup, yesId: Int, slot: Slot) {
        group.setOnCheckedChangeListener { _, checkedId ->
            setCaptureVisible(slot, checkedId == yesId)
        }
    }

    /** Shows/hides the capture block. Hiding also discards the captured image. */
    private fun setCaptureVisible(slot: Slot, visible: Boolean) {
        captureViews.getValue(slot).container.isVisible = visible
        if (!visible) clearImage(slot)
    }

    // ---------- Calibration ----------

    private fun setupCalibration() {
        rgCalibrated.setOnCheckedChangeListener { _, checkedId ->
            val yes = checkedId == R.id.rbCalibratedYes
            layoutCalibrationDetails.isVisible = yes
            if (!yes) {
                edtLastCalibrationDate.text = null
                edtCalibrationDueDate.text = null
            }
        }

        edtLastCalibrationDate.setOnClickListener { showDatePicker(edtLastCalibrationDate, pastOnly = true) }
        edtCalibrationDueDate.setOnClickListener { showDatePicker(edtCalibrationDueDate, pastOnly = false) }
    }

    private fun showDatePicker(target: EditText, pastOnly: Boolean) {
        val cal = Calendar.getInstance()
        DatePickerDialog(
            this,
            { _, year, month, day ->
                target.setText(String.format(Locale.US, "%02d-%02d-%04d", day, month + 1, year))
                target.error = null
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).apply {
            if (pastOnly) datePicker.maxDate = System.currentTimeMillis()
        }.show()
    }

    // ---------- Camera ----------

    private fun startCapture(slot: Slot) {
        if (isSubmitting) return
        pendingSlot = slot
        if (hasPermission(Manifest.permission.CAMERA)) {
            launchCamera(slot)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    private fun launchCamera(slot: Slot) {
        val uri = createImageUri(slot)
        pendingSlot = slot
        pendingUri = uri
        try {
            takePictureLauncher.launch(uri)
        } catch (e: ActivityNotFoundException) {
            pendingSlot = null
            pendingUri = null
            toast("No camera app found")
        }
    }

    private fun createImageUri(slot: Slot): Uri {
        val dir = File(cacheDir, "images").apply { mkdirs() }
        val file = File(dir, "${slot.name.lowercase(Locale.US)}_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
    }

    private fun showPreview(slot: Slot, uri: Uri) {
        val views = captureViews[slot] ?: return
        val bitmap = loadScaledBitmap(uri)
        if (bitmap != null) {
            views.preview.setImageBitmap(bitmap)
            views.preview.isVisible = true
            views.button.text = "Retake Image"
        }
    }

    private fun clearImage(slot: Slot) {
        val views = captureViews[slot] ?: return
        capturedImages.remove(slot)?.let { deleteImage(it) }
        views.preview.setImageDrawable(null)
        views.preview.isVisible = false
        views.button.text = "Capture Image"
    }

    private fun deleteImage(uri: Uri) {
        runCatching { contentResolver.delete(uri, null, null) }
    }

    private fun deleteAllImages() {
        capturedImages.values.forEach { deleteImage(it) }
        capturedImages.clear()
    }

    /** Decodes a downscaled bitmap so full-size camera photos don't exhaust memory. */
    private fun loadScaledBitmap(uri: Uri, reqWidth: Int = 720): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqWidth) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        bitmap?.let { rotateIfNeeded(it, uri) }
    } catch (e: Exception) {
        null
    }

    /** Many cameras store the rotation in EXIF instead of rotating the pixels. */
    private fun rotateIfNeeded(bitmap: Bitmap, uri: Uri): Bitmap {
        val orientation = contentResolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
        }
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    // ---------- Base64 ----------

    /** Returns "" when there is no image. Throws if a captured image cannot be read. */
    private fun toBase64(uri: Uri?): String {
        if (uri == null) return ""
        val source = loadScaledBitmap(uri, MAX_IMAGE_SIDE)
            ?: throw IllegalStateException("Unable to read a captured image. Please retake it.")

        val longest = maxOf(source.width, source.height)
        val bitmap = if (longest > MAX_IMAGE_SIDE) {
            val scale = MAX_IMAGE_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(
                source, (source.width * scale).toInt(), (source.height * scale).toInt(), true
            )
        } else source

        val output = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, output)
        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
    }

    // ---------- Submit: validate -> location -> encode -> API ----------

    private fun onSubmit() {
        if (isSubmitting) return
        val data = collectData() ?: return

        if (districtId <= 0 || dsoMobile.isBlank()) {
            toast("Session details missing. Please log in again.")
            return
        }

        if (!hasPermission(Manifest.permission.ACCESS_FINE_LOCATION) &&
            !hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        ) {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }

        val locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        if (!LocationManagerCompat.isLocationEnabled(locationManager)) {
            showSettingsDialog(
                "Please turn on location (GPS), then tap Submit again.",
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            )
            return
        }

        fetchLocationAndSubmit(data)
    }

    @SuppressLint("MissingPermission") // checked in onSubmit()
    private fun fetchLocationAndSubmit(data: PacsInspectionData) {
        setSubmitting(true, "Getting location...")

        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(10_000)
            .setDurationMillis(20_000)
            .build()
        val cancellation = CancellationTokenSource()
        locationCancellation = cancellation

        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(request, cancellation.token)
            .addOnSuccessListener(this) { location ->
                if (location == null) {
                    submissionFailed("Unable to get current location. Please try again.")
                } else {
                    buildRequestAndSend(data, location.latitude, location.longitude)
                }
            }
            .addOnFailureListener(this) {
                submissionFailed("Unable to get current location. Please try again.")
            }
    }

    private fun buildRequestAndSend(data: PacsInspectionData, latitude: Double, longitude: Double) {
        setSubmitting(true, "Submitting...")

        // Image encoding is heavy, so it runs off the main thread
        ioExecutor.execute {
            try {
                val request = PacsInspectionRequest(
                    districtId = districtId,
                    dsoMobile = dsoMobile,
                    mspCentreId = data.mspId,
                    mspCentreName = data.mspName,
                    dateOfInspection = nowIsoUtc(),
                    weighingMachineAvailable = data.weighingMachineAvailable,
                    weighingMachineImageBase64 = toBase64(data.weighingMachineImage),
                    isCalibrated = data.isCalibrated ?: false,
                    lastCalibrationDate = data.lastCalibrationDate?.let { toIsoDate(it) },
                    calibrationValidTill = data.calibrationValidTill?.let { toIsoDate(it) },
                    onlineQuantityQntls = data.onlineQuantityQntls,
                    quantityInPacsQntls = data.quantityInPacsQntls,
                    bagQuantity = data.bagQuantity,
                    bagQuality = data.bagQuality,
                    posMachineWorking = data.posMachineWorking,
                    posMachineImageBase64 = toBase64(data.posMachineImage),
                    moistureMeterWorking = data.moistureMeterWorking,
                    moistureMeterImageBase64 = toBase64(data.moistureMeterImage),
                    cctvInstalled = data.cctvInstalled,
                    cctvImageBase64 = toBase64(data.cctvImage),
                    latitude = latitude,
                    longitude = longitude
                )
                runOnUiThread { if (!isDestroyed) sendInspection(request) }
            } catch (e: Exception) {
                runOnUiThread { submissionFailed(e.message ?: "Unable to prepare images") }
            } catch (e: OutOfMemoryError) {
                runOnUiThread { submissionFailed("Not enough memory to process images") }
            }
        }
    }

    private fun sendInspection(request: PacsInspectionRequest) {
        submitCall = RetrofitClient.apiService.submitPacsInspection(request).also { call ->
            call.enqueue(object : Callback<PacsInspectionResponse> {
                override fun onResponse(
                    call: Call<PacsInspectionResponse>,
                    response: Response<PacsInspectionResponse>
                ) {
                    val body = if (response.isSuccessful) {
                        response.body()
                    } else {
                        runCatching {
                            Gson().fromJson(response.errorBody()?.string(), PacsInspectionResponse::class.java)
                        }.getOrNull()
                    }

                    if (response.isSuccessful && body?.success == true) {
                        showSuccess()
                    } else {
                        submissionFailed(body?.message ?: "Server error (code ${response.code()})")
                    }
                }

                override fun onFailure(call: Call<PacsInspectionResponse>, t: Throwable) {
                    if (!call.isCanceled) {
                        submissionFailed("Network error: ${t.localizedMessage ?: "Please check your connection"}")
                    }
                }
            })
        }
    }

    private fun showSuccess() {
        deleteAllImages()
        if (isFinishing || isDestroyed) return

        Toast.makeText(applicationContext, "Inspection Submitted successfully", Toast.LENGTH_LONG).show()
        finish() // returns to the DSO dashboard
    }

    private fun submissionFailed(reason: String) {
        if (isFinishing || isDestroyed) return
        setSubmitting(false) // stay on this page so the user can retry
        Toast.makeText(this, "Inspection submission failed: $reason", Toast.LENGTH_LONG).show()
    }

    private fun setSubmitting(submitting: Boolean, label: String? = null) {
        isSubmitting = submitting
        btnSubmit.isEnabled = !submitting
        btnSubmit.text = label ?: submitButtonText
        // Prevent rotation from restarting the screen mid-submission
        requestedOrientation = if (submitting) {
            ActivityInfo.SCREEN_ORIENTATION_LOCKED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    private fun showSettingsDialog(message: String, intent: Intent) {
        AlertDialog.Builder(this)
            .setTitle("Location required")
            .setMessage(message)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Open Settings") { _, _ -> startActivity(intent) }
            .show()
    }

    // ---------- Dates ----------

    private fun nowIsoUtc(): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }
            .format(Date())

    /** "dd-MM-yyyy" -> "yyyy-MM-ddT00:00:00.000Z" (no timezone shift of the picked date). */
    private fun toIsoDate(value: String): String {
        val (day, month, year) = value.split("-")
        return "$year-$month-${day}T00:00:00.000Z"
    }

    // ---------- Validation ----------

    private fun collectData(): PacsInspectionData? {
        // MSP centre
        val msp = mspCentres.find { it.id == selectedMspId }
        if (msp == null) {
            toast("Please select MSP Centre")
            return null
        }

        // Weighing machine
        val weighing = yesNo(rgWeighingMachine, R.id.rbWeighingYes, "weighing machine availability") ?: return null
        val weighingImg = if (weighing) (requireImage(Slot.WEIGHING_MACHINE, "weighing machine") ?: return null) else null

        // Calibration (only when machine is available)
        var isCalibrated: Boolean? = null
        var lastDate: String? = null
        var dueDate: String? = null
        if (weighing) {
            isCalibrated = yesNo(rgCalibrated, R.id.rbCalibratedYes, "calibration status") ?: return null
            if (isCalibrated) {
                lastDate = edtLastCalibrationDate.requiredText("Select last calibration date") ?: return null
                dueDate = edtCalibrationDueDate.requiredText("Select calibration valid till date") ?: return null
            }
        }

        // Bag quantity
        val bagQty = edtBagQuantity.text?.toString()?.trim()?.toIntOrNull()
        if (bagQty == null || bagQty <= 0) {
            edtBagQuantity.error = "Enter valid bag quantity"
            edtBagQuantity.requestFocus()
            toast("Enter valid bag quantity")
            return null
        }

        // Bag quality
        val bagQuality = when (rgBagQuality.checkedRadioButtonId) {
            R.id.rbBagGood -> "Good"
            R.id.rbBagAverage -> "Average"
            R.id.rbBagPoor -> "Poor"
            else -> { toast("Please select bag quality"); return null }
        }

        // POS
        val pos = yesNo(rgPosMachine, R.id.rbPosYes, "POS machine status") ?: return null
        val posImg = if (pos) (requireImage(Slot.POS_MACHINE, "POS machine") ?: return null) else null

        // Moisture meter
        val moisture = yesNo(rgMoistureMeter, R.id.rbMoistureYes, "moisture meter status") ?: return null
        val moistureImg = if (moisture) (requireImage(Slot.MOISTURE_METER, "moisture meter") ?: return null) else null

        // Quantity in PACS
        val quantityInPacs = edtQuantityInPacs.requiredPositiveDouble("Enter valid quantity in PACS") ?: return null

        // CCTV
        val cctv = yesNo(rgCctv, R.id.rbCctvYes, "CCTV status") ?: return null
        val cctvImg = if (cctv) (requireImage(Slot.CCTV, "CCTV") ?: return null) else null

        return PacsInspectionData(
            mspId = msp.id.toString(),
            mspName = msp.name.orEmpty(),
            weighingMachineAvailable = weighing,
            weighingMachineImage = weighingImg,
            isCalibrated = isCalibrated,
            lastCalibrationDate = lastDate,
            calibrationValidTill = dueDate,
            bagQuantity = bagQty,
            bagQuality = bagQuality,
            posMachineWorking = pos,
            posMachineImage = posImg,
            moistureMeterWorking = moisture,
            moistureMeterImage = moistureImg,
            onlineQuantityQntls = onlineQuantityQntls,
            quantityInPacsQntls = quantityInPacs,
            cctvInstalled = cctv,
            cctvImage = cctvImg
        )
    }

    private fun yesNo(group: RadioGroup, yesId: Int, name: String): Boolean? {
        if (group.checkedRadioButtonId == -1) {
            toast("Please select $name")
            return null
        }
        return group.checkedRadioButtonId == yesId
    }

    private fun requireImage(slot: Slot, name: String): Uri? =
        capturedImages[slot] ?: run {
            toast("Please capture $name image")
            null
        }

    private fun EditText.requiredText(message: String): String? {
        val value = text?.toString()?.trim().orEmpty()
        if (value.isEmpty()) {
            error = message
            requestFocus()
            toast(message)
            return null
        }
        return value
    }

    private fun EditText.requiredPositiveDouble(message: String): Double? {
        val value = text?.toString()?.trim()?.toDoubleOrNull()
        if (value == null || !value.isFinite() || value <= 0.0) {
            error = message
            requestFocus()
            toast(message)
            return null
        }
        return value
    }

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}