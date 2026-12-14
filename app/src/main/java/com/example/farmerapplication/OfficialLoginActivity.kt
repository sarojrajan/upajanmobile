package com.example.farmerapplication

import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import com.example.farmerapplication.dmsfc.DMSFCLoginActivity
import com.example.farmerapplication.dso.DSOLoginActivity
import com.example.farmerapplication.miller.MillerLoginActivity
import com.example.farmerapplication.msp.MSPLoginActivity

class OfficialLoginActivity : ComponentActivity() {

    private lateinit var btnMSPLogin: LinearLayout
    private lateinit var btnDSOLogin: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setContentView(R.layout.official_login_dashboard)

        // Initialize Views
        btnMSPLogin = findViewById(R.id.btnMSPLogin)
        btnDSOLogin = findViewById(R.id.btnDSOLogin)

        // MSP Login Click
        btnMSPLogin.setOnClickListener {
            val intent = Intent(this, MSPLoginActivity::class.java)
            startActivity(intent)
        }

        //DSO Login Click
        btnDSOLogin.setOnClickListener {
            val intent = Intent(this, DSOLoginActivity::class.java)
            startActivity(intent)
        }
    }
}