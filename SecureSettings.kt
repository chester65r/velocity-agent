package com.velocity.agent.core

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

class SecureSettings(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs = EncryptedSharedPreferences.create(
        context,
        "velocity_secure_vault",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )

    var foundryEndpoint: String
        get() = prefs.getString("foundry_endpoint", "https://chesterxonlineagentai-resource.openai.azure.com/openai/v1") ?: ""
        set(value) = prefs.edit().putString("foundry_endpoint", value.trim().trimEnd('/')).apply()

    var foundryApiKey: String
        get() = prefs.getString("foundry_api_key", "") ?: ""
        set(value) = prefs.edit().putString("foundry_api_key", value.trim()).apply()

    var fastModelDeployment: String
        get() = prefs.getString("fast_model", "model-router-1") ?: "model-router-1"
        set(value) = prefs.edit().putString("fast_model", value.trim()).apply()

    var deepModelDeployment: String
        get() = prefs.getString("deep_model", "gpt-6.2-astra") ?: "gpt-6.2-astra"
        set(value) = prefs.edit().putString("deep_model", value.trim()).apply()

    var defaultSalaryBand: Int
        get() = prefs.getInt("default_salary_band", 12000)
        set(value) = prefs.edit().putInt("default_salary_band", value).apply()
}
