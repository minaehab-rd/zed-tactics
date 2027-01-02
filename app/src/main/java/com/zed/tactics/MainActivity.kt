package com.zed.tactics
import android.app.Activity
import android.os.Bundle
class MainActivity : Activity() {
    private lateinit var view: GameView
    override fun onCreate(s: Bundle?) { super.onCreate(s); view = GameView(this); setContentView(view) }
    override fun onPause() { view.paused = true; super.onPause() }
}
