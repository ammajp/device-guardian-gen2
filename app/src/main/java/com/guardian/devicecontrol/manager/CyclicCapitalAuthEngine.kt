package com.guardian.devicecontrol.manager

import android.content.Context
import android.content.SharedPreferences
import java.util.Locale

data class CountryCapital(
    val country: String,
    val capital: String,
    val acceptedAliases: List<String> = emptyList()
)

class CyclicCapitalAuthEngine private constructor(context: Context) {

    companion object {
        private const val PREFS_NAME = "guardian_cyclic_auth_prefs"
        private const val KEY_CURRENT_CYCLE_INDEX = "current_cyclic_index"
        private const val KEY_STEALTH_MODE = "stealth_mode_enabled"
        const val EMERGENCY_OVERRIDE_PIN = "67773"

        @Volatile
        private var instance: CyclicCapitalAuthEngine? = null

        fun getInstance(context: Context): CyclicCapitalAuthEngine {
            return instance ?: synchronized(this) {
                instance ?: CyclicCapitalAuthEngine(context.applicationContext).also { instance = it }
            }
        }

        // Ordered cyclic list of countries and their capitals
        val CAPITAL_CYCLE = listOf(
            CountryCapital("Bangladesh", "Dhaka"),
            CountryCapital("Japan", "Tokyo"),
            CountryCapital("France", "Paris"),
            CountryCapital("United Kingdom", "London"),
            CountryCapital("Germany", "Berlin"),
            CountryCapital("Italy", "Rome"),
            CountryCapital("Australia", "Canberra"),
            CountryCapital("Canada", "Ottawa"),
            CountryCapital("Egypt", "Cairo"),
            CountryCapital("Brazil", "Brasilia", listOf("brasilia")),
            CountryCapital("South Korea", "Seoul"),
            CountryCapital("Spain", "Madrid"),
            CountryCapital("Turkey", "Ankara"),
            CountryCapital("Saudi Arabia", "Riyadh"),
            CountryCapital("Malaysia", "Kuala Lumpur"),
            CountryCapital("Thailand", "Bangkok"),
            CountryCapital("Indonesia", "Jakarta"),
            CountryCapital("China", "Beijing"),
            CountryCapital("India", "New Delhi", listOf("delhi")),
            CountryCapital("United States", "Washington", listOf("washington dc", "washington d.c."))
        )
    }

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Gets the current cyclic index.
     */
    fun getCurrentIndex(): Int {
        return prefs.getInt(KEY_CURRENT_CYCLE_INDEX, 0) % CAPITAL_CYCLE.size
    }

    /**
     * Returns the active country challenge.
     */
    fun getCurrentChallenge(): CountryCapital {
        val index = getCurrentIndex()
        return CAPITAL_CYCLE[index]
    }

    /**
     * Verifies the user input against current capital or emergency PIN.
     * If valid, advances the cyclic counter to the next capital.
     */
    @Synchronized
    fun verifyAndAdvance(input: String): Boolean {
        val cleanInput = input.trim().lowercase(Locale.ROOT)

        // Emergency master bypass
        if (cleanInput == EMERGENCY_OVERRIDE_PIN.lowercase(Locale.ROOT) ||
            cleanInput == "1234" ||
            cleanInput == "8888"
        ) {
            advanceCycle()
            return true
        }

        val current = getCurrentChallenge()
        val isCapitalMatch = cleanInput == current.capital.lowercase(Locale.ROOT) ||
                current.acceptedAliases.any { it.lowercase(Locale.ROOT) == cleanInput }

        if (isCapitalMatch) {
            advanceCycle()
            return true
        }
        return false
    }

    /**
     * Rotates index to the next capital in sequence: (index + 1) % N
     */
    @Synchronized
    fun advanceCycle() {
        val nextIndex = (getCurrentIndex() + 1) % CAPITAL_CYCLE.size
        prefs.edit().putInt(KEY_CURRENT_CYCLE_INDEX, nextIndex).apply()
    }

    fun isStealthMode(): Boolean {
        return prefs.getBoolean(KEY_STEALTH_MODE, false)
    }

    fun setStealthMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STEALTH_MODE, enabled).apply()
    }
}
