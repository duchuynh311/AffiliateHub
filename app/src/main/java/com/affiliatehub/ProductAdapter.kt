package com.affiliatehub

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class ProductAdapter(
    private val context: Context,
    private var items: List<Product>,
    private var isDoneTab: Boolean
) : BaseAdapter() {

    private val inflater = LayoutInflater.from(context)
    private val dateFmt = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())

    fun updateData(newItems: List<Product>, doneTab: Boolean) {
        items = newItems
        isDoneTab = doneTab
        notifyDataSetChanged()
    }

    override fun getCount(): Int = items.size
    override fun getItem(position: Int): Product = items[position]
    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val view: View
        val holder: ViewHolder
        if (convertView == null) {
            view = inflater.inflate(R.layout.item_product, parent, false)
            holder = ViewHolder(
                ivThumb = view.findViewById(R.id.ivThumb),
                tvName = view.findViewById(R.id.tvName),
                tvDate = view.findViewById(R.id.tvDate),
                badgePrompt = view.findViewById(R.id.badgePrompt),
                badgeOrig = view.findViewById(R.id.badgeOrig),
                badgeX2 = view.findViewById(R.id.badgeX2),
                btnQuickCopy = view.findViewById(R.id.btnQuickCopy)
            )
            view.tag = holder
        } else {
            view = convertView
            holder = view.tag as ViewHolder
        }

        val item = items[position]
        holder.tvName.text = item.name

        if (isDoneTab && item.doneAt > 0L) {
            holder.tvDate.visibility = View.VISIBLE
            holder.tvDate.text = "Đăng: ${dateFmt.format(Date(item.doneAt))}"
        } else {
            holder.tvDate.visibility = View.GONE
        }

        ImageCache.loadThumb(holder.ivThumb, item.images.firstOrNull(), 300)

        setBadge(holder.badgePrompt, item.hasPrompt())
        setBadge(holder.badgeOrig, item.hasOrig())
        setBadge(holder.badgeX2, item.hasX2())

        holder.btnQuickCopy.setOnClickListener {
            MediaHelper.copyText(context, "Cap+Tag", item.capTag())
        }

        return view
    }

    private fun setBadge(view: TextView, active: Boolean) {
        view.setBackgroundResource(if (active) R.drawable.bg_badge_on else R.drawable.bg_badge_off)
        view.setTextColor(
            context.getColor(if (active) R.color.text_primary else R.color.text_secondary)
        )
    }

    private class ViewHolder(
        val ivThumb: ImageView,
        val tvName: TextView,
        val tvDate: TextView,
        val badgePrompt: TextView,
        val badgeOrig: TextView,
        val badgeX2: TextView,
        val btnQuickCopy: Button
    )
}
