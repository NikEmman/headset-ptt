package local.headsetptt

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        status = TextView(this).apply { textSize = 18f }
        val open = Button(this).apply {
            text = "Ρυθμίσεις προσβασιμότητας"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            addView(status)
            addView(open)
        })
    }

    override fun onResume() {
        super.onResume()
        status.text = if (PttService.running) {
            "Ενεργό. Άνοιξε το Push to talk στο Claude και πάτα το κουμπί των ακουστικών: μία φορά για να μιλήσεις, άλλη μία για αποστολή."
        } else {
            "Ανενεργό. Ενεργοποίησε το «Headset PTT» στις ρυθμίσεις προσβασιμότητας."
        }
    }
}
