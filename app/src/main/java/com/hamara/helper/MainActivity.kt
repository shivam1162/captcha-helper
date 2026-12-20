package com.hamara.helper

import android.accessibilityservice.AccessibilityServiceInfo
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.View
import android.view.accessibility.AccessibilityManager
import android.view.autofill.AutofillManager
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText

class MainActivity : AppCompatActivity() {

    private lateinit var cardControl: MaterialCardView
    private lateinit var tvStatus: TextView
    private lateinit var btnEnableService: MaterialButton
    private lateinit var tvOpenSettings: TextView
    private lateinit var tvCredentialStatus: TextView
    private lateinit var etUsername: TextInputEditText
    private lateinit var etPassword: TextInputEditText
    private lateinit var btnSaveCredentials: MaterialButton
    private lateinit var btnClearCredentials: MaterialButton
    private lateinit var cardBattery: MaterialCardView
    private lateinit var tvBatteryStatus: TextView
    private lateinit var btnAllowUnrestricted: MaterialButton
    private lateinit var tvAppBatterySettings: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }

        cardControl = findViewById(R.id.cardControl)
        tvStatus = findViewById(R.id.tvStatus)
        btnEnableService = findViewById(R.id.btnEnableService)
        tvOpenSettings = findViewById(R.id.tvOpenSettings)
        tvCredentialStatus = findViewById(R.id.tvCredentialStatus)
        etUsername = findViewById(R.id.etUsername)
        etPassword = findViewById(R.id.etPassword)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            etUsername.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            etPassword.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        btnSaveCredentials = findViewById(R.id.btnSaveCredentials)
        btnClearCredentials = findViewById(R.id.btnClearCredentials)
        cardBattery = findViewById(R.id.cardBattery)
        tvBatteryStatus = findViewById(R.id.tvBatteryStatus)
        btnAllowUnrestricted = findViewById(R.id.btnAllowUnrestricted)
        tvAppBatterySettings = findViewById(R.id.tvAppBatterySettings)

        btnEnableService.setOnClickListener {
            val isServiceRunning = isAccessibilityServiceEnabled(this, CaptchaAccessibilityService::class.java)
            if (!isServiceRunning) {
                openAccessibilitySettings()
            } else {
                // Toggle paused state
                val prefs = getSharedPreferences(CaptchaAccessibilityService.PREFS_NAME, Context.MODE_PRIVATE)
                val isCurrentlyPaused = prefs.getBoolean(CaptchaAccessibilityService.KEY_IS_PAUSED, false)
                prefs.edit().putBoolean(CaptchaAccessibilityService.KEY_IS_PAUSED, !isCurrentlyPaused).apply()
                updateServiceStatus()
            }
        }

        tvOpenSettings.setOnClickListener {
            openAccessibilitySettings()
        }

        btnSaveCredentials.setOnClickListener {
            saveCredentialsFromInputs()
        }

        btnClearCredentials.setOnClickListener {
            CredentialStore.clearCredentials(this)
            etUsername.text?.clear()
            etPassword.text?.clear()
            updateCredentialStatus()
            Toast.makeText(this, getString(R.string.msg_credentials_cleared), Toast.LENGTH_SHORT).show()
        }

        btnAllowUnrestricted.setOnClickListener {
            requestIgnoreBatteryOptimizations()
        }

        tvAppBatterySettings.setOnClickListener {
            openAppDetailsSettings()
        }

        CredentialStore.getCredentials(this)?.let { saved ->
            etUsername.setText(saved.username)
            etPassword.setText(saved.password)
        }
    }

    override fun onResume() {
        super.onResume()
        updateServiceStatus()
        updateCredentialStatus()
        updateBatteryStatus()
    }

    private fun saveCredentialsFromInputs() {
        val username = etUsername.text?.toString()?.trim().orEmpty()
        val password = etPassword.text?.toString().orEmpty()

        if (username.isEmpty()) {
            etUsername.error = getString(R.string.err_username_required)
            etUsername.requestFocus()
            return
        }
        if (password.isEmpty()) {
            etPassword.error = getString(R.string.err_password_required)
            etPassword.requestFocus()
            return
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(AutofillManager::class.java)?.cancel()
        }
        CredentialStore.saveCredentials(this, username, password)
        etUsername.setText(username)
        updateCredentialStatus()
        Toast.makeText(this, getString(R.string.msg_credentials_saved), Toast.LENGTH_SHORT).show()
    }

    private fun updateCredentialStatus() {
        val savedUser = CredentialStore.getSavedUsername(this)
        if (savedUser != null) {
            tvCredentialStatus.text = getString(R.string.credentials_saved_for, savedUser)
            tvCredentialStatus.setTextColor(ContextCompat.getColor(this, R.color.active_green))
            btnClearCredentials.visibility = View.VISIBLE
        } else {
            tvCredentialStatus.text = getString(R.string.credentials_not_saved)
            tvCredentialStatus.setTextColor(ContextCompat.getColor(this, R.color.text_muted))
            btnClearCredentials.visibility = View.GONE
        }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivity(intent)
    }

    @SuppressLint("BatteryLife")
    private fun requestIgnoreBatteryOptimizations() {
        try {
            val intent = Intent(
                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
                openAppDetailsSettings()
            }
        }
    }

    private fun openAppDetailsSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        } catch (_: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return pm.isIgnoringBatteryOptimizations(packageName)
    }

    private fun updateBatteryStatus() {
        if (isIgnoringBatteryOptimizations()) {
            tvBatteryStatus.text = getString(R.string.battery_status_unrestricted)
            tvBatteryStatus.setTextColor(ContextCompat.getColor(this, R.color.active_green))
            cardBattery.setStrokeColor(ContextCompat.getColor(this, R.color.active_green))
            btnAllowUnrestricted.visibility = View.GONE
        } else {
            tvBatteryStatus.text = getString(R.string.battery_status_optimized)
            tvBatteryStatus.setTextColor(ContextCompat.getColor(this, R.color.paused_amber))
            cardBattery.setStrokeColor(ContextCompat.getColor(this, R.color.paused_amber))
            btnAllowUnrestricted.visibility = View.VISIBLE
        }
    }

    private fun updateServiceStatus() {
        val isServiceRunning = isAccessibilityServiceEnabled(this, CaptchaAccessibilityService::class.java)

        if (!isServiceRunning) {
            tvStatus.text = getString(R.string.status_inactive)
            tvStatus.setTextColor(ContextCompat.getColor(this, R.color.crimson_red))
            cardControl.setStrokeColor(ContextCompat.getColor(this, R.color.crimson_red))

            btnEnableService.text = getString(R.string.btn_enable)
            btnEnableService.isEnabled = true
            btnEnableService.setBackgroundColor(ContextCompat.getColor(this, R.color.crimson_red))
            btnEnableService.setTextColor(ContextCompat.getColor(this, R.color.pure_white))

            tvOpenSettings.visibility = View.GONE
        } else {
            tvOpenSettings.visibility = View.VISIBLE

            val prefs = getSharedPreferences(CaptchaAccessibilityService.PREFS_NAME, Context.MODE_PRIVATE)
            val isPaused = prefs.getBoolean(CaptchaAccessibilityService.KEY_IS_PAUSED, false)

            if (isPaused) {
                tvStatus.text = getString(R.string.status_paused)
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.paused_amber))
                cardControl.setStrokeColor(ContextCompat.getColor(this, R.color.paused_amber))

                btnEnableService.text = getString(R.string.btn_resume)
                btnEnableService.isEnabled = true
                btnEnableService.setBackgroundColor(ContextCompat.getColor(this, R.color.active_green))
                btnEnableService.setTextColor(ContextCompat.getColor(this, R.color.black_bg))
            } else {
                tvStatus.text = getString(R.string.status_active)
                tvStatus.setTextColor(ContextCompat.getColor(this, R.color.active_green))
                cardControl.setStrokeColor(ContextCompat.getColor(this, R.color.active_green))

                btnEnableService.text = getString(R.string.btn_pause)
                btnEnableService.isEnabled = true
                btnEnableService.setBackgroundColor(ContextCompat.getColor(this, R.color.crimson_red))
                btnEnableService.setTextColor(ContextCompat.getColor(this, R.color.pure_white))
            }
        }
    }

    private fun isAccessibilityServiceEnabled(context: Context, serviceClass: Class<*>): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        for (enabledService in enabledServices) {
            val enabledServiceInfo = enabledService.resolveInfo.serviceInfo
            if (enabledServiceInfo.packageName == context.packageName &&
                enabledServiceInfo.name == serviceClass.name) {
                return true
            }
        }
        return false
    }
}
