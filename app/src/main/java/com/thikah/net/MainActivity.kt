package com.thikah.net

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.concurrent.thread
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var powerButton: Button
    private lateinit var statusText: TextView
    private lateinit var pingText: TextView
    private val VPN_REQUEST_CODE = 100

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(48, 48, 48, 48)
        }

        val titleText = TextView(this).apply {
            text = "ثقة نت • مسرّع الاتصال"
            textSize = 24f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        }

        val subtitleText = TextView(this).apply {
            text = "تقليل البينغ للألعاب والبث المباشر بضغطة زر"
            textSize = 14f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 80)
        }

        powerButton = Button(this).apply {
            text = "تفعيل الآن"
            textSize = 22f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            isAllCaps = false
        }

        val btnParams = LinearLayout.LayoutParams(480, 480).apply {
            gravity = Gravity.CENTER
        }
        powerButton.layoutParams = btnParams

        statusText = TextView(this).apply {
            text = "الحالة: غير مفعّل (اتصال عادي)"
            textSize = 17f
            setTextColor(Color.parseColor("#F87171"))
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 70, 0, 16)
        }

        pingText = TextView(this).apply {
            text = "سرعة الاستجابة (Ping): جاري الفحص..."
            textSize = 15f
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
        }

        rootLayout.addView(titleText)
        rootLayout.addView(subtitleText)
                rootLayout.setBackgroundColor(Color.parseColor("#0F172A"))
        rootLayout.addView(ShieldSignalView(), LinearLayout.LayoutParams(240, 170).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = 20 })
        pingText.background = GradientDrawable().apply { setColor(Color.parseColor("#1E293B")); cornerRadius = 36f; setStroke(2, Color.parseColor("#334155")) }
        pingText.setPadding(40, 24, 40, 24)
        
        rootLayout.addView(powerButton)
        rootLayout.addView(statusText)
        rootLayout.addView(pingText)

        setContentView(rootLayout)

        updateUI(DnsVpnService.isRunning)
        measurePing()

        powerButton.setOnClickListener {
            if (DnsVpnService.isRunning) {
                val intent = Intent(this, DnsVpnService::class.java).apply {
                    action = DnsVpnService.ACTION_DISCONNECT
                }
                startService(intent)
                updateUI(false)
                measurePing()
            } else {
                val intent = VpnService.prepare(this)
                if (intent != null) {
                    startActivityForResult(intent, VPN_REQUEST_CODE)
                } else {
                    onActivityResult(VPN_REQUEST_CODE, Activity.RESULT_OK, null)
                }
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_REQUEST_CODE && resultCode == Activity.RESULT_OK) {
            val intent = Intent(this, DnsVpnService::class.java).apply {
                action = DnsVpnService.ACTION_CONNECT
            }
            ContextCompat.startForegroundService(this, intent)
            
            updateUI(true)
            measurePing()
        }
    }

    private fun updateUI(connected: Boolean) {
        val circleDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            if (connected) {
                setColor(Color.parseColor("#10B981"))
                setStroke(12, Color.parseColor("#34D399"))
            } else {
                setColor(Color.parseColor("#2563EB"))
                setStroke(12, Color.parseColor("#60A5FA"))
            }
        }
        powerButton.background = circleDrawable

        if (connected) {
            powerButton.text = "مفعّل\n(إيقاف)"
            statusText.text = "الحالة: المسار السريع نشط ⚡"
            statusText.setTextColor(Color.parseColor("#34D399"))
        } else {
            powerButton.text = "تفعيل\nالسرعة"
            statusText.text = "الحالة: غير مفعّل (اتصال عادي)"
            statusText.setTextColor(Color.parseColor("#F87171"))
        }
    }

    private fun measurePing() {
        pingText.text = "سرعة الاستجابة (Ping): جاري القياس..."
        thread {
            try {
                val startTime = System.currentTimeMillis()
                Socket().use { socket ->
                    socket.connect(InetSocketAddress("1.1.1.1",53), 2500)
                }
                val ping = System.currentTimeMillis() - startTime
                runOnUiThread {
                    pingText.text = "سرعة الاستجابة (Ping): ${ping} ms"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    pingText.text = "سرعة الاستجابة (Ping): الشبكة ضعيفة"
                }
            }
        }
    

    private inner class ShieldSignalView : View(this) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7f; strokeCap = Paint.Cap.ROUND; color = Color.parseColor("#10B981") }
        override fun onDraw(c: Canvas) {
            val cx = width / 2f; val cy = height * 0.36f; val r = width * 0.22f
            val path = Path().apply { moveTo(cx, cy - r); lineTo(cx + r, cy - r * 0.6f); quadTo(cx + r, cy + r * 0.6f, cx, cy + r); quadTo(cx - r, cy + r * 0.6f, cx - r, cy - r * 0.6f); close() }
            c.drawPath(path, p); p.color = Color.parseColor("#06B6D4")
            for (i in 1..2) c.drawArc(cx - r * 0.45f * i, cy + r * 0.9f, cx + r * 0.45f * i, cy + r * (1.2f + i * 0.35f), 225f, 90f, false, p)
        }
    }
}
