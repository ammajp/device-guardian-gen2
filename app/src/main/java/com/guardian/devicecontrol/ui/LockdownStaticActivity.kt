package com.guardian.devicecontrol.ui

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.manager.AdminAuthManager
import java.util.Collections
import java.util.Locale

/**
 * LockdownStaticActivity:
 * Triggered whenever an uninstallation, privilege revocation, or admin disable attempt is detected.
 *
 * Requirements:
 * 1. Screen NEVER turns off (FLAG_KEEP_SCREEN_ON, non-dismissible, no back button).
 * 2. Unlocks ONLY with the administrator PIN / Master Code.
 * 3. The 0-9 dialpad dynamically shifts/scrambles its button positions every 2 minutes.
 */
class LockdownStaticActivity : AppCompatActivity() {

    private lateinit var authManager: AdminAuthManager

    private lateinit var tvPinDisplay: TextView
    private lateinit var tvPinError: TextView
    private lateinit var tvShiftCountdown: TextView
    private lateinit var btnKeyBackspace: Button
    private lateinit var btnKeyUnlock: Button

    private val digitButtons = mutableListOf<Button>()
    private val currentDigits = mutableListOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
    private val enteredPinBuffer = StringBuilder()

    private var shiftTimer: CountDownTimer? = null
    private val SHIFT_INTERVAL_MS = 120_000L // 2 minutes

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Ensure the screen remains permanently ON and visible above lockscreen
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_FULLSCREEN or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        )
        setFinishOnTouchOutside(false)

        setContentView(R.layout.activity_lockdown_static)
        authManager = AdminAuthManager.getInstance(this)

        initViews()
        shuffleKeypad()
        startReshuffleTimer()
    }

    private fun initViews() {
        tvPinDisplay = findViewById(R.id.tvPinDisplay)
        tvPinError = findViewById(R.id.tvPinError)
        tvShiftCountdown = findViewById(R.id.tvShiftCountdown)
        btnKeyBackspace = findViewById(R.id.btnKeyBackspace)
        btnKeyUnlock = findViewById(R.id.btnKeyUnlock)

        val buttonIds = listOf(
            R.id.btnKey0, R.id.btnKey1, R.id.btnKey2,
            R.id.btnKey3, R.id.btnKey4, R.id.btnKey5,
            R.id.btnKey6, R.id.btnKey7, R.id.btnKey8,
            R.id.btnKey9
        )

        for (id in buttonIds) {
            val btn = findViewById<Button>(id)
            digitButtons.add(btn)
            btn.setOnClickListener {
                onDigitPressed(btn.text.toString())
            }
        }

        btnKeyBackspace.setOnClickListener {
            if (enteredPinBuffer.isNotEmpty()) {
                enteredPinBuffer.deleteCharAt(enteredPinBuffer.length - 1)
                updatePinDisplay()
            }
        }

        btnKeyUnlock.setOnClickListener {
            verifyAndUnlock()
        }

        updatePinDisplay()
    }

    /**
     * Randomly shuffles the 10 numeric keypad digits across all 10 buttons.
     */
    private fun shuffleKeypad() {
        Collections.shuffle(currentDigits)
        for (i in digitButtons.indices) {
            digitButtons[i].text = currentDigits[i]
        }
    }

    /**
     * Resets and starts the 2-minute countdown timer that shifts keypad positions.
     */
    private fun startReshuffleTimer() {
        shiftTimer?.cancel()
        shiftTimer = object : CountDownTimer(SHIFT_INTERVAL_MS, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val totalSecs = millisUntilFinished / 1000
                val mins = totalSecs / 60
                val secs = totalSecs % 60
                tvShiftCountdown.text = String.format(Locale.US, "Keypad reshuffles in: %02d:%02d", mins, secs)
            }

            override fun onFinish() {
                shuffleKeypad()
                Toast.makeText(this@LockdownStaticActivity, "Keypad positions reshuffled!", Toast.LENGTH_SHORT).show()
                startReshuffleTimer()
            }
        }.start()
    }

    private fun onDigitPressed(digit: String) {
        if (enteredPinBuffer.length < 12) {
            enteredPinBuffer.append(digit)
            updatePinDisplay()
            tvPinError.visibility = View.GONE
        }
    }

    private fun updatePinDisplay() {
        if (enteredPinBuffer.isEmpty()) {
            tvPinDisplay.text = "● ● ● ●"
        } else {
            val masked = "● ".repeat(enteredPinBuffer.length).trim()
            tvPinDisplay.text = masked
        }
    }

    private fun verifyAndUnlock() {
        val pin = enteredPinBuffer.toString().trim()
        if (pin.isEmpty()) {
            tvPinError.visibility = View.VISIBLE
            tvPinError.text = "Please enter your administrator PIN."
            return
        }

        if (authManager.verifyMasterCode(pin)) {
            Toast.makeText(this, "Administrator Authenticated. Lockdown Lifted.", Toast.LENGTH_LONG).show()
            shiftTimer?.cancel()
            // Direct to home screen
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
            finish()
        } else {
            tvPinError.visibility = View.VISIBLE
            tvPinError.text = "Access Denied: Invalid Master PIN."
            enteredPinBuffer.clear()
            updatePinDisplay()
            // Immediately scramble keypad on failed attempt for anti-observation defense
            shuffleKeypad()
        }
    }

    override fun onBackPressed() {
        // Disallow back button dismissal
    }

    override fun onDestroy() {
        super.onDestroy()
        shiftTimer?.cancel()
    }
}
