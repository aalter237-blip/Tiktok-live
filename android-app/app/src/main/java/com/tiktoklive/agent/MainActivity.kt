package com.tiktoklive.agent

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.tiktoklive.agent.core.AppSettings
import com.tiktoklive.agent.core.LiveAgent
import com.tiktoklive.agent.databinding.ActivityMainBinding
import com.tiktoklive.agent.ui.FeedAdapter
import com.tiktoklive.agent.ui.FeedItem

/**
 * الشاشة الرئيسية — اتصال بالبث، تدفق حي، إحصاءات، وتحكم (إيقاف مؤقت / كتم / تجربة صوت).
 * الهاتف هنا هو كل النظام: قراءة الشات، التفكير، العرض، والنطق من السماعة.
 */
class MainActivity : AppCompatActivity(), LiveAgent.UiCallback {

    private lateinit var binding: ActivityMainBinding
    private lateinit var settings: AppSettings
    private lateinit var agent: LiveAgent
    private lateinit var feedAdapter: FeedAdapter

    private var connected = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        settings = AppSettings(this)
        agent = LiveAgent(applicationContext, settings, this)

        feedAdapter = FeedAdapter()
        binding.rvFeed.apply {
            layoutManager = LinearLayoutManager(this@MainActivity).apply {
                stackFromEnd = true
            }
            adapter = feedAdapter
        }

        binding.etUsername.setText(settings.lastUsername)
        updateConnectButton()

        binding.btnConnect.setOnClickListener {
            if (agent.running) {
                agent.stop()
                connected = false
                binding.tvState.text = getString(R.string.state_idle)
                binding.tvState.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            } else {
                val username = binding.etUsername.text.toString().replace("@", "").trim()
                if (username.isBlank()) {
                    binding.tvState.text = "اكتب اسم مستخدم تيك توك أولاً"
                    return@setOnClickListener
                }
                agent.start(username)
            }
            updateConnectButton()
        }

        binding.tgPause.setOnCheckedChangeListener { _, isChecked ->
            if (agent.running) agent.setPaused(isChecked)
        }

        binding.tgMute.setOnCheckedChangeListener { _, isChecked ->
            agent.setTtsMuted(isChecked)
        }

        binding.btnTestVoice.setOnClickListener {
            agent.speakTest(getString(R.string.tts_test_text))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        // لو تغير اسم المستخدم المحفوظ أثناء الإعدادات
        if (binding.etUsername.text.isNullOrBlank() && settings.lastUsername.isNotBlank()) {
            binding.etUsername.setText(settings.lastUsername)
        }
    }

    private fun updateConnectButton() {
        if (agent.running) {
            binding.btnConnect.text = getString(R.string.btn_disconnect)
            binding.btnConnect.backgroundTintList =
                android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.bg_input)
                )
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            binding.btnConnect.text = getString(R.string.btn_connect)
            binding.btnConnect.backgroundTintList =
                android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.accent_pink)
                )
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ═══════════════════ استرجاعات الوكيل (الخيط الرئيسي) ═══════════════════

    override fun onFeedItem(item: FeedItem) {
        feedAdapter.add(item)
        binding.tvFeedEmpty.visibility = android.view.View.GONE
        binding.rvFeed.scrollToPosition(feedAdapter.itemCount - 1)
    }

    override fun onStats(stats: LiveAgent.Stats) {
        binding.tvViewers.text = formatCount(stats.viewers)
        binding.tvLikes.text = formatCount(stats.likes)
        binding.tvReplies.text = stats.replies.toString()
        binding.tvQueue.text = stats.queueLen.toString()
    }

    override fun onConnectionState(state: LiveAgent.ConnState, detail: String) {
        when (state) {
            LiveAgent.ConnState.CONNECTING -> {
                connected = false
                binding.tvState.text = getString(R.string.state_connecting, detail)
                binding.tvState.setTextColor(ContextCompat.getColor(this, R.color.warn_orange))
            }

            LiveAgent.ConnState.CONNECTED -> {
                connected = true
                binding.tvState.text = getString(R.string.state_connected, detail)
                binding.tvState.setTextColor(ContextCompat.getColor(this, R.color.ok_green))
            }

            LiveAgent.ConnState.ERROR -> {
                binding.tvState.text = getString(R.string.state_error, detail)
                binding.tvState.setTextColor(ContextCompat.getColor(this, R.color.badge_error))
            }

            LiveAgent.ConnState.IDLE -> {
                connected = false
                binding.tvState.text = getString(R.string.state_idle)
                binding.tvState.setTextColor(ContextCompat.getColor(this, R.color.text_secondary))
            }
        }
        updateConnectButton()
    }

    private fun formatCount(n: Long): String = when {
        n >= 1_000_000 -> String.format("%.1fM", n / 1_000_000.0)
        n >= 1_000 -> String.format("%.1fK", n / 1_000.0)
        else -> n.toString()
    }

    override fun onDestroy() {
        super.onDestroy()
        agent.destroy()
    }
}
