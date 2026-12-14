package com.example.farmerapplication.models

import com.google.gson.annotations.SerializedName

// ---------- MSP Centre dropdown ----------

data class DsoMspCenterResponse(
    @SerializedName("status_code") val statusCode: Int?,
    @SerializedName("data") val data: List<DsoMspCenter>?
)

data class DsoMspCenter(
    @SerializedName("msP_centre_id") val id: Long,
    @SerializedName("msP_centre_name") val name: String?
) {
    // Used by the Spinner to display the item
    override fun toString(): String = name.orEmpty()
}

// ---------- Submit inspection ----------

data class PacsInspectionRequest(
    @SerializedName("districtId") val districtId: Int,
    @SerializedName("dsO_Mobile") val dsoMobile: String,
    @SerializedName("mspCentreID") val mspCentreId: String,
    @SerializedName("mspCentreName") val mspCentreName: String,
    @SerializedName("dateOfInspection") val dateOfInspection: String,
    @SerializedName("weighingMachineAvailable") val weighingMachineAvailable: Boolean,
    @SerializedName("weighingMachineImageBase64") val weighingMachineImageBase64: String,
    @SerializedName("isCalibrated") val isCalibrated: Boolean,
    @SerializedName("lastCalibrationDate") val lastCalibrationDate: String?,
    @SerializedName("calibrationValidTill") val calibrationValidTill: String?,
    @SerializedName("onlineQuantityQntls") val onlineQuantityQntls: Double,
    @SerializedName("quantityInPacsQntls") val quantityInPacsQntls: Double,
    @SerializedName("bagQuantity") val bagQuantity: Int,
    @SerializedName("bagQuality") val bagQuality: String,
    @SerializedName("posMachineWorking") val posMachineWorking: Boolean,
    @SerializedName("posMachineImageBase64") val posMachineImageBase64: String,
    @SerializedName("moistureMeterWorking") val moistureMeterWorking: Boolean,
    @SerializedName("moistureMeterImageBase64") val moistureMeterImageBase64: String,
    @SerializedName("cctvInstalled") val cctvInstalled: Boolean,
    @SerializedName("cctvImageBase64") val cctvImageBase64: String,
    @SerializedName("latitude") val latitude: Double,
    @SerializedName("longitude") val longitude: Double
)

data class PacsInspectionResponse(
    @SerializedName("success") val success: Boolean?,
    @SerializedName("message") val message: String?,
    @SerializedName("id") val id: Int?
)