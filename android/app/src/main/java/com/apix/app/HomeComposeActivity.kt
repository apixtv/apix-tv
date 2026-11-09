package com.apix.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.apix.app.ui.Home.HomeRoot
import com.apix.app.ui.theme.APiXTheme

class HomeComposeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            APiXTheme(darkTheme = true) {
                HomeRoot(
                    onOpenLive = {
                        val isAuthorized = GateActivity.isBypassed(this) || com.apix.app.iptv.IptvAccount.isActive(this)
                        if (!isAuthorized) {
                            com.apix.app.security.Enforcement.wipeChannelCache(this)
                            android.widget.Toast.makeText(this, "يرجى إدخال كود التفعيل للوصول إلى قنوات البث", android.widget.Toast.LENGTH_LONG).show()
                            startActivity(Intent(this, GateActivity::class.java))
                        } else {
                            startActivity(Intent(this, ComposeActivity::class.java))
                        }
                    }
                )
            }
        }
    }
}
