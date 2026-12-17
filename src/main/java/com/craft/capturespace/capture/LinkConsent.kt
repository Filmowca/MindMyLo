package com.craft.capturespace.capture

import android.app.Activity
import android.app.AlertDialog
import com.craft.capturespace.App
import com.craft.capturespace.R

/**
 * Asked once, on the first shared link: may the app read that link's public page?
 * The answer is saved as the "Fetch previews for links I share" setting and can be changed there.
 */
object LinkConsent {
    fun show(a: Activity, onAnswer: (Boolean) -> Unit) {
        var answered = false
        val answer = { fetch: Boolean ->
            if (!answered) {
                answered = true
                App.instance.settings.linkPreviews = if (fetch) "on" else "off"
                onAnswer(fetch)
            }
        }
        AlertDialog.Builder(a)
            .setTitle(a.getString(R.string.link_consent_title))
            .setMessage(a.getString(R.string.link_consent_msg))
            .setPositiveButton(a.getString(R.string.btn_fetch_previews)) { _, _ -> answer(true) }
            .setNegativeButton(a.getString(R.string.btn_not_now)) { _, _ -> answer(false) }
            .setOnCancelListener { if (!answered) { answered = true; onAnswer(false); App.instance.settings.linkPreviews = "ask" } }
            .show()
    }
}
