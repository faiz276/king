package com.fanclub.kinglive

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.widget.Toast

/**
 * Creator credits. Required by the NOTICE file of this project: forks and redistributions must keep
 * these links visible in the app menu and the first-run screen.
 */
object Credits {
    const val CREATOR = "Earnocintara"
    const val X_URL = "https://x.com/Earnocintara"
    const val GITHUB_URL = "https://github.com/faiz276/king"

    fun open(a: Activity, url: String) {
        try { a.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        catch (_: Exception) { Toast.makeText(a, url, Toast.LENGTH_LONG).show() }
    }
}
