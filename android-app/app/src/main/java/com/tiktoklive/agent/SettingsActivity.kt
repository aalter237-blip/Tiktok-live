package com.tiktoklive.agent

import android.content.Context
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.tiktoklive.agent.databinding.ActivitySettingsBinding

/**
 * شاشة الإعدادات — المفاتيح، الشخصية، الحدود، الفلاتر، الأحداث، والنطق.
 * تُحفظ في SharedPreferences وتقرأها طبقة الوكيل مباشرة.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val prefs = getSharedPreferences("live_agent", Context.MODE_PRIVATE)

        // تحميل القيم الحالية
        binding.etGroqKeys.setText(prefs.getString("groq_keys", "") ?: "")
        binding.etGeminiKeys.setText(prefs.getString("gemini_keys", "") ?: "")

        binding.etAgentName.setText(prefs.getString("agent_name", "المساعد") ?: "")
        binding.etDialect.setText(prefs.getString("dialect", "خليجي") ?: "")
        binding.etSellerName.setText(prefs.getString("seller_name", "") ?: "")
        binding.etProductName.setText(prefs.getString("product_name", "منتجنا الخاص") ?: "")
        binding.etPrice.setText(prefs.getString("product_price", "تسعة وتسعين ريال فقط") ?: "")
        binding.etLink.setText(prefs.getString("product_link", "الرابط في البايو") ?: "")
        binding.etNotes.setText(
            prefs.getString("product_notes", "التوصيل متاح لكل المدن والدفع عند الاستلام") ?: ""
        )

        binding.etCooldown.setText(prefs.getString("cooldown_sec", "4") ?: "4")
        binding.etMaxRpm.setText(prefs.getString("max_rpm", "12") ?: "12")
        binding.etReplyChars.setText(prefs.getString("reply_chars", "160") ?: "160")

        binding.chkBlockLinks.isChecked = prefs.getBoolean("block_links", true)
        binding.chkIgnoreEmoji.isChecked = prefs.getBoolean("ignore_emoji", true)
        binding.etBannedWords.setText(
            prefs.getString("banned_words", null) ?: AppSettingsDefaults.DEFAULT_BANNED
        )

        binding.chkWelcomeJoins.isChecked = prefs.getBoolean("welcome_joins", true)
        binding.chkThankFollows.isChecked = prefs.getBoolean("thank_follows", true)
        binding.chkThankGifts.isChecked = prefs.getBoolean("thank_gifts", true)
        binding.chkThankLikes.isChecked = prefs.getBoolean("thank_likes", true)

        binding.chkReadName.isChecked = prefs.getBoolean("read_name", true)
        binding.chkReadComment.isChecked = prefs.getBoolean("read_comment", true)
        binding.chkAnnounce.isChecked = prefs.getBoolean("announce_on_start", true)

        binding.btnSave.setOnClickListener {
            prefs.edit()
                .putString("groq_keys", binding.etGroqKeys.text.toString().trim())
                .putString("gemini_keys", binding.etGeminiKeys.text.toString().trim())
                .putString("agent_name", binding.etAgentName.text.toString().trim().ifBlank { "المساعد" })
                .putString("dialect", binding.etDialect.text.toString().trim().ifBlank { "خليجي" })
                .putString("seller_name", binding.etSellerName.text.toString().trim())
                .putString("product_name", binding.etProductName.text.toString().trim())
                .putString("product_price", binding.etPrice.text.toString().trim())
                .putString("product_link", binding.etLink.text.toString().trim())
                .putString("product_notes", binding.etNotes.text.toString().trim())
                .putString("cooldown_sec", binding.etCooldown.text.toString().trim())
                .putString("max_rpm", binding.etMaxRpm.text.toString().trim())
                .putString("reply_chars", binding.etReplyChars.text.toString().trim())
                .putBoolean("block_links", binding.chkBlockLinks.isChecked)
                .putBoolean("ignore_emoji", binding.chkIgnoreEmoji.isChecked)
                .putString("banned_words", binding.etBannedWords.text.toString().trim())
                .putBoolean("welcome_joins", binding.chkWelcomeJoins.isChecked)
                .putBoolean("thank_follows", binding.chkThankFollows.isChecked)
                .putBoolean("thank_gifts", binding.chkThankGifts.isChecked)
                .putBoolean("thank_likes", binding.chkThankLikes.isChecked)
                .putBoolean("read_name", binding.chkReadName.isChecked)
                .putBoolean("read_comment", binding.chkReadComment.isChecked)
                .putBoolean("announce_on_start", binding.chkAnnounce.isChecked)
                .apply()

            Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
