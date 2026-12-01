package com.guardian.devicecontrol.ui

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.CountDownTimer
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.manager.UsageQuotaManager
import java.util.Locale

class CityChallengeActivity : AppCompatActivity() {

    private lateinit var quotaManager: UsageQuotaManager

    private lateinit var tvTimerCountdown: TextView
    private lateinit var tvCitiesScore: TextView
    private lateinit var pbCitiesProgress: ProgressBar
    private lateinit var etCityInput: EditText
    private lateinit var btnAddCity: Button
    private lateinit var tvCityFeedback: TextView
    private lateinit var tvAcceptedCitiesList: TextView
    private lateinit var btnExitChallenge: Button

    private var countDownTimer: CountDownTimer? = null
    private val enteredCities = linkedSetOf<String>()
    private var isChallengeCompleted = false

    companion object {
        const val TARGET_CITIES_COUNT = 500
        const val CHALLENGE_DURATION_MS = 70_000L // 70 seconds
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_city_challenge)

        quotaManager = UsageQuotaManager.getInstance(this)

        initViews()
        startCountdownTimer()
    }

    private fun initViews() {
        tvTimerCountdown = findViewById(R.id.tvTimerCountdown)
        tvCitiesScore = findViewById(R.id.tvCitiesScore)
        pbCitiesProgress = findViewById(R.id.pbCitiesProgress)
        etCityInput = findViewById(R.id.etCityInput)
        btnAddCity = findViewById(R.id.btnAddCity)
        tvCityFeedback = findViewById(R.id.tvCityFeedback)
        tvAcceptedCitiesList = findViewById(R.id.tvAcceptedCitiesList)
        btnExitChallenge = findViewById(R.id.btnExitChallenge)

        btnAddCity.setOnClickListener {
            processInput()
        }

        etCityInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND || actionId == EditorInfo.IME_ACTION_DONE) {
                processInput()
                true
            } else {
                false
            }
        }

        btnExitChallenge.setOnClickListener {
            goHome()
        }
    }

    private fun startCountdownTimer() {
        countDownTimer = object : CountDownTimer(CHALLENGE_DURATION_MS, 1000L) {
            override fun onTick(millisUntilFinished: Long) {
                val totalSecs = millisUntilFinished / 1000
                val mins = totalSecs / 60
                val secs = totalSecs % 60
                val formatted = String.format(Locale.US, "%02d:%02d", mins, secs)
                tvTimerCountdown.text = formatted

                if (totalSecs <= 20) {
                    tvTimerCountdown.setTextColor(Color.parseColor("#EF4444"))
                }
            }

            override fun onFinish() {
                tvTimerCountdown.text = "00:00"
                if (!isChallengeCompleted) {
                    tvCityFeedback.text = "Time expired! You needed 500 cities. 7-hour lockout continues."
                    tvCityFeedback.setTextColor(Color.parseColor("#EF4444"))
                    Toast.makeText(this@CityChallengeActivity, "Challenge Failed! Browser remains locked.", Toast.LENGTH_LONG).show()
                    goHome()
                }
            }
        }.start()
    }

    private fun processInput() {
        val raw = etCityInput.text.toString().trim()
        if (raw.isEmpty()) return

        // Support comma, semicolon, or newline separated list
        val candidates = raw.split(',', ';', '\n')
        var addedCount = 0

        for (item in candidates) {
            val city = item.trim().lowercase(Locale.US)
            if (city.isEmpty()) continue

            if (enteredCities.contains(city)) {
                tvCityFeedback.text = "Already entered: ${capitalize(city)}"
                tvCityFeedback.setTextColor(Color.parseColor("#F59E0B"))
            } else if (WorldCitiesData.isValidCity(city)) {
                enteredCities.add(city)
                addedCount++
            } else {
                tvCityFeedback.text = "Not recognized: '$item'. Must be a world city."
                tvCityFeedback.setTextColor(Color.parseColor("#EF4444"))
            }
        }

        etCityInput.setText("")

        if (addedCount > 0) {
            val count = enteredCities.size
            tvCitiesScore.text = "$count / $TARGET_CITIES_COUNT"
            pbCitiesProgress.progress = count
            tvCityFeedback.text = "Added $addedCount cities! ($count/$TARGET_CITIES_COUNT)"
            tvCityFeedback.setTextColor(Color.parseColor("#10B981"))

            // Update accepted list
            tvAcceptedCitiesList.text = enteredCities.map { capitalize(it) }.joinToString(", ")

            if (count >= TARGET_CITIES_COUNT) {
                onChallengeWon()
            }
        }
    }

    private fun onChallengeWon() {
        isChallengeCompleted = true
        countDownTimer?.cancel()

        quotaManager.unlockBrowserLockoutEarly()

        Toast.makeText(
            this,
            "🎉 EXTRAORDINARY! 500 World Cities Verified! 7-Hour Lockout Lifted!",
            Toast.LENGTH_LONG
        ).show()

        finish()
    }

    private fun capitalize(text: String): String {
        return text.split(' ').joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        }
    }

    private fun goHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        startActivity(homeIntent)
        finish()
    }

    override fun onBackPressed() {
        goHome()
    }

    override fun onDestroy() {
        super.onDestroy()
        countDownTimer?.cancel()
    }
}
