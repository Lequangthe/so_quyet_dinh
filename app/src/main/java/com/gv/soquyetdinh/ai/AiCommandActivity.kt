package com.gv.soquyetdinh.ai

import android.app.Activity
import android.os.Bundle
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Activity trong suốt, chỉ để AI/ADB gọi lệnh: giữ tiến trình ở foreground trong lúc chạy
 * (tránh bị hệ thống giết giữa chừng khi chép nhiều PDF), tự đóng khi xong.
 */
class AiCommandActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val args = HashMap<String, String>()
        intent.extras?.let { b ->
            for (key in b.keySet()) {
                @Suppress("DEPRECATION")
                b.get(key)?.let { args[key] = it.toString() }
            }
        }
        val app = applicationContext
        val self = this
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val res = AiCommands.execute(app, args)
            Log.i("SqdAi", res.toString())
            withContext(Dispatchers.Main) {
                if (!self.isFinishing) self.finish()
            }
        }
    }
}
