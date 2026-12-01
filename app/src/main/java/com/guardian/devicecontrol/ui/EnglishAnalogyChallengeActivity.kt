package com.guardian.devicecontrol.ui

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.receiver.AdminReceiver

class EnglishAnalogyChallengeActivity : AppCompatActivity() {

    private lateinit var tvAnalogyStage: TextView
    private lateinit var tvAnalogyCount: TextView
    private lateinit var pbAnalogyProgress: ProgressBar
    private lateinit var cardPuzzle: LinearLayout
    private lateinit var tvAnalogyPrompt: TextView
    private lateinit var btnChoiceA: Button
    private lateinit var btnChoiceB: Button
    private lateinit var btnChoiceC: Button
    private lateinit var btnChoiceD: Button
    private lateinit var etAnalogyInput: EditText
    private lateinit var btnSubmitWritten: Button
    private lateinit var tvAnalogyFeedback: TextView
    private lateinit var cardComplete: LinearLayout
    private lateinit var btnUninstallNow: Button
    private lateinit var btnExitAnalogy: Button

    private var currentSolvedCount = 0
    private var currentItem: AnalogyItem? = null

    companion object {
        private const val PREFS_NAME = "guardian_analogy_prefs"
        private const val KEY_SOLVED_COUNT = "analogy_solved_count"
        const val TARGET_ANALOGIES = 500
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_analogy_challenge)

        loadProgress()
        initViews()
        displayNextAnalogy()
    }

    private fun loadProgress() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        currentSolvedCount = prefs.getInt(KEY_SOLVED_COUNT, 0)
    }

    private fun saveProgress() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_SOLVED_COUNT, currentSolvedCount).apply()
    }

    private fun initViews() {
        tvAnalogyStage = findViewById(R.id.tvAnalogyStage)
        tvAnalogyCount = findViewById(R.id.tvAnalogyCount)
        pbAnalogyProgress = findViewById(R.id.pbAnalogyProgress)
        cardPuzzle = findViewById(R.id.cardPuzzle)
        tvAnalogyPrompt = findViewById(R.id.tvAnalogyPrompt)
        btnChoiceA = findViewById(R.id.btnChoiceA)
        btnChoiceB = findViewById(R.id.btnChoiceB)
        btnChoiceC = findViewById(R.id.btnChoiceC)
        btnChoiceD = findViewById(R.id.btnChoiceD)
        etAnalogyInput = findViewById(R.id.etAnalogyInput)
        btnSubmitWritten = findViewById(R.id.btnSubmitWritten)
        tvAnalogyFeedback = findViewById(R.id.tvAnalogyFeedback)
        cardComplete = findViewById(R.id.cardComplete)
        btnUninstallNow = findViewById(R.id.btnUninstallNow)
        btnExitAnalogy = findViewById(R.id.btnExitAnalogy)

        val choiceButtons = listOf(btnChoiceA, btnChoiceB, btnChoiceC, btnChoiceD)
        for (btn in choiceButtons) {
            btn.setOnClickListener {
                checkAnswer(btn.text.toString())
            }
        }

        btnSubmitWritten.setOnClickListener {
            val text = etAnalogyInput.text.toString().trim()
            if (text.isNotEmpty()) {
                checkAnswer(text)
            }
        }

        etAnalogyInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO) {
                val text = etAnalogyInput.text.toString().trim()
                if (text.isNotEmpty()) {
                    checkAnswer(text)
                }
                true
            } else {
                false
            }
        }

        btnUninstallNow.setOnClickListener {
            // Launch standard Android uninstaller
            val intent = Intent(Intent.ACTION_DELETE).apply {
                data = Uri.parse("package:$packageName")
            }
            startActivity(intent)
        }

        btnExitAnalogy.setOnClickListener {
            finish()
        }
    }

    private fun displayNextAnalogy() {
        if (currentSolvedCount >= TARGET_ANALOGIES) {
            handleChallengeComplete()
            return
        }

        val item = EnglishAnalogyData.getAnalogy(currentSolvedCount)
        currentItem = item

        tvAnalogyStage.text = "Analogy #${currentSolvedCount + 1} of $TARGET_ANALOGIES"
        val pct = (currentSolvedCount * 100) / TARGET_ANALOGIES
        tvAnalogyCount.text = "$currentSolvedCount / $TARGET_ANALOGIES ($pct%)"
        pbAnalogyProgress.progress = currentSolvedCount

        tvAnalogyPrompt.text = item.getPrompt()
        etAnalogyInput.setText("")
        tvAnalogyFeedback.text = ""

        val options = item.getAllOptions()
        val buttons = listOf(btnChoiceA, btnChoiceB, btnChoiceC, btnChoiceD)
        for (i in buttons.indices) {
            if (i < options.size) {
                buttons[i].visibility = View.VISIBLE
                buttons[i].text = options[i]
            } else {
                buttons[i].visibility = View.GONE
            }
        }
    }

    private fun checkAnswer(userAnswer: String) {
        val item = currentItem ?: return
        if (userAnswer.equals(item.answer, ignoreCase = true)) {
            currentSolvedCount++
            saveProgress()

            tvAnalogyFeedback.setTextColor(Color.parseColor("#10B981"))
            tvAnalogyFeedback.text = "✅ Correct! Moving to next analogy..."

            if (currentSolvedCount >= TARGET_ANALOGIES) {
                handleChallengeComplete()
            } else {
                displayNextAnalogy()
            }
        } else {
            tvAnalogyFeedback.setTextColor(Color.parseColor("#EF4444"))
            tvAnalogyFeedback.text = "❌ Incorrect ('$userAnswer'). Try again!"
        }
    }

    private fun handleChallengeComplete() {
        cardPuzzle.visibility = View.GONE
        cardComplete.visibility = View.VISIBLE
        tvAnalogyStage.text = "500 Analogies Completed"
        tvAnalogyCount.text = "500 / 500 (100%)"
        pbAnalogyProgress.progress = TARGET_ANALOGIES

        // Lift DPM uninstall blocks
        AdminReceiver.allowTemporaryUninstall(this)
        Toast.makeText(this, "Challenge Complete! Uninstallation lock lifted.", Toast.LENGTH_LONG).show()
    }
}
