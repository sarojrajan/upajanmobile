package com.example.farmerapplication.models

import com.google.gson.annotations.SerializedName

data class SlotBookingStatusResponse(
    @SerializedName("status_code")
    val statusCode: Int?,

    @SerializedName("slotBooking_status")
    val slotBookingStatus: Int?
)