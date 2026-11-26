package app.dsi_app.features.contacts

import android.content.ActivityNotFoundException
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Website
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.Intents.Insert
import android.provider.ContactsContract.RawContacts
import android.widget.Toast
import app.dsi_app.R
import app.dsi_app.core.dsi.DsiCard
import app.dsi_app.core.dsi.EmailLabel
import app.dsi_app.core.dsi.PhoneLabel

/**
 * Opens the phone's own new-contact screen filled in from [card]. The user reviews and saves it there, so the app needs
 * no contacts permission. It is a one-time copy.
 */
fun addToPhoneContacts(ctx: Context, card: DsiCard) {
    fun row(mimeType: String, column: String, value: String) = ContentValues().apply {
        put(Data.MIMETYPE, mimeType)
        put(column, value)
    }
    val rows = card.phones.map { row(Phone.CONTENT_ITEM_TYPE, Phone.NUMBER, it.storable).apply { put(Phone.TYPE, phoneType(it.label)) } } +
        card.emails.map { row(Email.CONTENT_ITEM_TYPE, Email.ADDRESS, it.address).apply { put(Email.TYPE, emailType(it.label)) } } +
        card.webLinks.map { row(Website.CONTENT_ITEM_TYPE, Website.URL, it) }
    val intent = Intent(Insert.ACTION).setType(RawContacts.CONTENT_TYPE)
        .putExtra(Insert.NAME, card.fn)
        .putExtra(Insert.COMPANY, card.org)
        .putExtra(Insert.JOB_TITLE, card.title)
        .putParcelableArrayListExtra(Insert.DATA, ArrayList(rows))
    try { ctx.startActivity(intent) }
    catch (_: ActivityNotFoundException) { Toast.makeText(ctx, R.string.no_contacts_app, Toast.LENGTH_SHORT).show() }
}

private fun phoneType(label: PhoneLabel) = when (label) {
    PhoneLabel.MOBILE -> Phone.TYPE_MOBILE
    PhoneLabel.WORK_MOBILE -> Phone.TYPE_WORK_MOBILE
    PhoneLabel.HOME -> Phone.TYPE_HOME
    PhoneLabel.WORK -> Phone.TYPE_WORK
    PhoneLabel.FAX -> Phone.TYPE_OTHER_FAX
    PhoneLabel.HOME_FAX -> Phone.TYPE_FAX_HOME
    PhoneLabel.WORK_FAX -> Phone.TYPE_FAX_WORK
    PhoneLabel.PAGER -> Phone.TYPE_PAGER
    PhoneLabel.WORK_PAGER -> Phone.TYPE_WORK_PAGER
    PhoneLabel.OTHER -> Phone.TYPE_OTHER
}

private fun emailType(label: EmailLabel) = when (label) {
    EmailLabel.HOME -> Email.TYPE_HOME
    EmailLabel.WORK -> Email.TYPE_WORK
    EmailLabel.OTHER -> Email.TYPE_OTHER
}
