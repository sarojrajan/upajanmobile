package com.example.farmerapplication.dso

import android.Manifest
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.ActivityNotFoundException
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import android.widget.Button
import com.example.farmerapplication.R
import java.io.File
import java.util.Calendar
import java.util.Locale

/** Everything collected on this screen – ready to be sent to the API later. */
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
    }

    // MSP centre – hardcoded for now, will come from API later.
    // mspId is kept in the background (not shown on screen).
    private val mspId = "2036401010"
    private val mspName = "SILLI"

    private enum class Slot {
        WEIGHING_MACHINE, POS_MACHINE, MOISTURE_METER, CCTV
    }

    private class CaptureViews(val container: View, val button: Button, val preview: ImageView)

    private val captureViews = mutableMapOf<Slot, CaptureViews>()
    private val capturedImages = mutableMapOf<Slot, Uri>()
    private var pendingSlot: Slot? = null
    private var pendingUri: Uri? = null

    // Views
    private lateinit var txtMspName: TextView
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
                capturedImages[slot]?.let { old -> runCatching { contentResolver.delete(old, null, null) } }
                capturedImages[slot] = uri
                showPreview(slot, uri)
            } else {
                runCatching { contentResolver.delete(uri, null, null) }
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

    // ---------- Lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.pacs_inspection)

        bindViews()
        restoreState(savedInstanceState)

        txtMspName.text = mspName

        setupYesNoSections()
        setupCalibration()

        captureViews.forEach { (slot, views) ->
            views.button.setOnClickListener { startCapture(slot) }
            views.preview.setOnClickListener { startCapture(slot) } // tap preview to retake
        }

        btnSubmit.setOnClickListener { onSubmit() }

        setupBackPressHandler()
    }

    // ---------- Back press: confirm before discarding entered data ----------

    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (hasUnsavedInput()) showDiscardConfirmation() else finish()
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
                capturedImages.values.forEach { uri -> runCatching { contentResolver.delete(uri, null, null) } }
                capturedImages.clear()
                finish()
            }
            .show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingSlot?.let { outState.putString(KEY_PENDING_SLOT, it.name) }
        pendingUri?.let { outState.putString(KEY_PENDING_URI, it.toString()) }
        capturedImages.forEach { (slot, uri) ->
            outState.putString(KEY_CAPTURED_PREFIX + slot.name, uri.toString())
        }
    }

    private fun restoreState(state: Bundle?) {
        state ?: return
        pendingSlot = state.getString(KEY_PENDING_SLOT)?.let { Slot.valueOf(it) }
        pendingUri = state.getString(KEY_PENDING_URI)?.let { Uri.parse(it) }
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
        txtMspName = findViewById(R.id.txtMspName)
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
        val views = captureViews.getValue(slot)
        views.container.isVisible = visible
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
        pendingSlot = slot
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            == PackageManager.PERMISSION_GRANTED
        ) {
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
        capturedImages.remove(slot)?.let { runCatching { contentResolver.delete(it, null, null) } }
        views.preview.setImageDrawable(null)
        views.preview.isVisible = false
        views.button.text = "Capture Image"
    }

    /** Decodes a downscaled bitmap so several full-size camera photos don't exhaust memory. */
    private fun loadScaledBitmap(uri: Uri, reqWidth: Int = 720): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= reqWidth) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (e: Exception) {
        null
    }

    // ---------- Validation & submit ----------

    private fun onSubmit() {
        val data = collectData() ?: return

        // TODO: Replace with API call once the endpoints are provided.
        // data.mspId, data.weighingMachineImage, etc. are all available here.
        toast("Inspection for ${data.mspName} is ready to submit")
    }

    private fun collectData(): PacsInspectionData? {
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

        // Bag quality (image capture removed)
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

        // Quantity available online (currently fixed at 1200 Qntls)
        val quantityInPacs = edtQuantityInPacs.requiredPositiveDouble("Enter valid quantity in PACS") ?: return null

        // CCTV
        val cctv = yesNo(rgCctv, R.id.rbCctvYes, "CCTV status") ?: return null
        val cctvImg = if (cctv) (requireImage(Slot.CCTV, "CCTV") ?: return null) else null

        return PacsInspectionData(
            mspId = mspId,
            mspName = mspName,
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

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
