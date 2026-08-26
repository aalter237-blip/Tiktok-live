package com.tiktoklive.agent.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.tiktoklive.agent.R
import com.tiktoklive.agent.databinding.ItemFeedBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FeedAdapter : RecyclerView.Adapter<FeedAdapter.Holder>() {

    private val items = ArrayList<FeedItem>()
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun add(item: FeedItem) {
        items.add(item)
        // حد أقصى للأسطر حتى لا تتضخم الذاكرة في بث طويل
        if (items.size > MAX_ITEMS) {
            val extra = items.size - MAX_ITEMS
            for (i in 0 until extra) items.removeAt(0)
            notifyDataSetChanged()
        } else {
            notifyItemInserted(items.size - 1)
        }
    }

    fun clear() {
        items.clear()
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemFeedBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    inner class Holder(private val binding: ItemFeedBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: FeedItem) {
            binding.tvTime.text = timeFormat.format(Date(item.ts))
            binding.tvBody.text = item.text

            val ctx = binding.root.context
            val info: Triple<String, Int, Boolean> = when (item.kind) {
                FeedItem.Kind.CHAT -> Triple(ctx.getString(R.string.badge_chat), R.color.badge_chat, false)
                FeedItem.Kind.REPLY -> Triple(ctx.getString(R.string.badge_reply), R.color.badge_reply, true)
                FeedItem.Kind.GIFT -> Triple(ctx.getString(R.string.badge_gift), R.color.badge_gift, false)
                FeedItem.Kind.FOLLOW -> Triple(ctx.getString(R.string.badge_follow), R.color.badge_follow, false)
                FeedItem.Kind.SHARE -> Triple(ctx.getString(R.string.badge_share), R.color.badge_share, false)
                FeedItem.Kind.JOIN -> Triple(ctx.getString(R.string.badge_join), R.color.badge_join, false)
                FeedItem.Kind.LIKE -> Triple(ctx.getString(R.string.badge_like), R.color.badge_like, false)
                FeedItem.Kind.BLOCKED -> Triple(ctx.getString(R.string.badge_blocked), R.color.badge_blocked, false)
                FeedItem.Kind.SKIPPED -> Triple(ctx.getString(R.string.badge_skipped), R.color.badge_skipped, false)
                FeedItem.Kind.SYSTEM -> Triple(ctx.getString(R.string.badge_system), R.color.badge_system, false)
                FeedItem.Kind.ERROR -> Triple(ctx.getString(R.string.badge_error), R.color.badge_error, false)
            }
            val (badgeText, badgeColor, isReply) = info

            binding.tvBadge.text = badgeText
            binding.tvBadge.background.setTint(ContextCompat.getColor(ctx, badgeColor))

            binding.feedRow.setBackgroundResource(
                if (isReply) R.drawable.bg_reply_item else R.drawable.bg_feed_item
            )

            binding.tvBody.setTextColor(
                ContextCompat.getColor(
                    ctx,
                    when (item.kind) {
                        FeedItem.Kind.REPLY -> R.color.text_primary
                        FeedItem.Kind.ERROR -> R.color.badge_error
                        FeedItem.Kind.SYSTEM -> R.color.accent_cyan
                        FeedItem.Kind.BLOCKED, FeedItem.Kind.SKIPPED -> R.color.text_secondary
                        else -> R.color.text_primary
                    }
                )
            )
        }
    }

    companion object {
        private const val MAX_ITEMS = 300
    }
}

