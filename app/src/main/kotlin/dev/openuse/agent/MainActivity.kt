package dev.openuse.agent

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 120, 48, 48)
        }
        setContentView(list)
    }

    // Re-run on every return so the report is current after the owner changes a setting.
    override fun onResume() {
        super.onResume()
        list.removeAllViews()
        list.addView(TextView(this).apply { text = "OpenUse doctor"; textSize = 24f })
        for (check in Doctor.run(this)) {
            list.addView(TextView(this).apply {
                text = (if (check.ok) "✓  " else "✗  ") + check.name
                textSize = 18f
                setTextColor(if (check.ok) Color.rgb(0x1B, 0x8A, 0x3A) else Color.rgb(0xC6, 0x28, 0x28))
                gravity = Gravity.START
                setPadding(0, 24, 0, 0)
            })
        }
    }
}
