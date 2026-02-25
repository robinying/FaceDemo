package com.robin.facedemo.ui.main

import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.robin.facedemo.R
import com.robin.facedemo.ui.list.FaceListActivity
import com.robin.facedemo.ui.scan.FaceActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        findViewById<android.view.View>(R.id.btnOpenFace).setOnClickListener {
            startActivity(Intent(this, FaceActivity::class.java))
        }

        findViewById<android.view.View>(R.id.btnFaceList).setOnClickListener {
            startActivity(Intent(this, FaceListActivity::class.java))
        }
    }
}
