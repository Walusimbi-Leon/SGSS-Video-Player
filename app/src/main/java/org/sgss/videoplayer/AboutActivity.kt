package org.sgss.videoplayer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton

class AboutActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_about)

        findViewById<ImageButton>(R.id.btnAboutBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.tvAboutVersion).text = "Version ${getVersionName()}"

        findViewById<MaterialButton>(R.id.btnDonate).setOnClickListener {
            openUrl("https://donate-to-sgss.pages.dev/")
        }

        val linksContainer = findViewById<LinearLayout>(R.id.linksList)
        val links = listOf(
            "Amazon Author Page" to "https://www.amazon.com/author/walusimbileon",
            "GitHub" to "https://www.github.com/Walusimbi-Leon",
            "LinkedIn" to "https://www.linkedin.com/in/walusimbileon",
            "SGSS on LinkedIn" to "https://www.linkedin.com/company/sgss-org",
            "Join the community on Discord" to "https://discord.gg/sRdgEJmDwp",
            "Email: walusimbileon2@gmail.com" to "mailto:walusimbileon2@gmail.com"
        )

        val dp = resources.displayMetrics.density
        links.forEach { (label, url) ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                setBackgroundColor(ContextCompat.getColor(this@AboutActivity, R.color.bg_surface))
                val padH = (16 * dp).toInt()
                val padV = (14 * dp).toInt()
                setPadding(padH, padV, padH, padV)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (8 * dp).toInt() }
                isClickable = true
                isFocusable = true
                setOnClickListener { openUrl(url) }
            }
            val tvTitle = TextView(this).apply {
                text = label
                setTextColor(ContextCompat.getColor(this@AboutActivity, R.color.text_primary))
                textSize = 14f
            }
            val tvSub = TextView(this).apply {
                text = url.removePrefix("mailto:")
                setTextColor(ContextCompat.getColor(this@AboutActivity, R.color.text_secondary))
                textSize = 12f
                maxLines = 1
            }
            card.addView(tvTitle)
            card.addView(tvSub)
            linksContainer.addView(card)
        }
    }

    private fun getVersionName(): String = runCatching {
        packageManager.getPackageInfo(packageName, 0).versionName ?: "2.0.0"
    }.getOrDefault("2.0.0")

    private fun openUrl(url: String) {
        val action = if (url.startsWith("mailto:")) Intent.ACTION_SENDTO else Intent.ACTION_VIEW
        runCatching {
            startActivity(Intent(action, Uri.parse(url)))
        }
    }
}
