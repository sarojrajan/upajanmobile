package com.example.farmerapplication.dso

import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import com.example.farmerapplication.R
import com.example.farmerapplication.MainDashboardActivity  // adjust package if different

class DSODashboardActivity : ComponentActivity() {

    private lateinit var btnPacsInspection: LinearLayout

    // Prevents opening the same screen twice on fast double-taps
    private var lastClickTime = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.dso_dashboard_main)

        val prefs = getSharedPreferences("dso_prefs", MODE_PRIVATE)
        val officerName = intent.getStringExtra("officer_name")
            ?: prefs.getString("officer_name", null)
            ?: "DSO"

        findViewById<TextView>(R.id.txtWelcomeDSO).text = officerName

        findViewById<ImageView>(R.id.btnLogout).setOnClickListener {
            showLogoutConfirmation()
        }

        findViewById<ImageView>(R.id.btnProfile).setOnClickListener {
            // TODO: open DSO profile screen
        }

        btnPacsInspection = findViewById(R.id.btnPacsInspection)
        btnPacsInspection.setOnClickListener {
            if (isDoubleClick()) return@setOnClickListener
            openPacsInspection(officerName)
        }

        setupBackPressHandler()
    }

    private fun openPacsInspection(officerName: String) {
        val intent = Intent(this, PacsInspectionActivity::class.java).apply {
            putExtra("officer_name", officerName)
        }
        try {
            // Do NOT call finish() here – pressing back on the inspection
            // screen should return to this dashboard.
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "Unable to open PACS Inspection", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isDoubleClick(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastClickTime < 800) return true
        lastClickTime = now
        return false
    }

    // Logout confirmation dialog
    private fun showLogoutConfirmation() {
        AlertDialog.Builder(this)
            .setTitle("Logout")
            .setMessage("Are you sure you want to logout?")
            .setIcon(R.drawable.ic_logout)
            .setNegativeButton("No", null)
            .setPositiveButton("Yes") { _, _ -> logoutDSO() }
            .show()
    }

    private fun logoutDSO() {
        // Clear saved session (token, user info)
        getSharedPreferences("dso_prefs", MODE_PRIVATE).edit().clear().apply()

        val loginIntent = Intent(this, MainDashboardActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(loginIntent)
        finish()
    }

    // Intercept system back press to trigger logout confirmation
    private fun setupBackPressHandler() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    showLogoutConfirmation()
                }
            }
        )
    }
}