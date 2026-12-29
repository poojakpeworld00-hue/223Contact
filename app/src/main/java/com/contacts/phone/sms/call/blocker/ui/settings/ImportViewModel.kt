package com.contacts.phone.sms.call.blocker.ui.settings

import android.Manifest
import android.content.ContentProviderOperation
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** [export]: Export tab. [pick]: 0 = SIM / save file, 1 = .vcf file / share. */
data class ImportUiState(
    val export: Boolean = false,
    val pick: Int = 0,
    val sim: List<Pair<String, String>> = emptyList(),
    val keys: List<String> = emptyList(),
    val busy: Boolean = false,
)

/**
 * Import & export (ported from the old app): SIM numbers are copied into the phone's contacts, skipping numbers
 * already saved; a .vcf import is handed to the system contacts app; export writes one multi-vCard file.
 */
class ImportViewModel(private val app: Context) : ViewModel() {
    private val _state = MutableStateFlow(ImportUiState())
    val state: StateFlow<ImportUiState> = _state.asStateFlow()

    fun setTab(export: Boolean) = _state.update { it.copy(export = export, pick = 0) }
    fun pick(i: Int) = _state.update { it.copy(pick = i) }

    fun load() = viewModelScope.launch {
        val sim = withContext(Dispatchers.IO) { simContacts() }
        val keys = withContext(Dispatchers.IO) { lookupKeys() }
        _state.update { it.copy(sim = sim, keys = keys) }
    }

    /** Copies the SIM contacts; [done] gets (added, skipped). */
    fun importSim(done: (Int, Int) -> Unit) {
        val list = _state.value.sim
        if (_state.value.busy || list.isEmpty()) return
        _state.update { it.copy(busy = true) }
        viewModelScope.launch {
            val (added, skipped) = withContext(Dispatchers.IO) { copySim(list) }
            _state.update { it.copy(busy = false) }
            load()
            done(added, skipped)
        }
    }

    /** Writes every contact as one .vcf to [to]; [done] gets success. */
    fun export(to: Uri, done: (Boolean) -> Unit) = viewModelScope.launch {
        _state.update { it.copy(busy = true) }
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                app.contentResolver.openInputStream(vcardUri())!!.use { i -> app.contentResolver.openOutputStream(to)!!.use { o -> i.copyTo(o) } }
            }.isSuccess
        }
        _state.update { it.copy(busy = false) }
        done(ok)
    }

    /** One .vcf holding every contact (the contacts provider builds it). */
    fun vcardUri(): Uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_MULTI_VCARD_URI, Uri.encode(_state.value.keys.joinToString(":")))

    private fun canRead() = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** The numbers on the SIM as (name, number); empty without a SIM, without contacts access, or when the phone hides them. */
    private fun simContacts(): List<Pair<String, String>> {
        if (!canRead()) return emptyList()
        return runCatching {
            app.contentResolver.query(Uri.parse("content://icc/adn"), arrayOf("name", "number"), null, null, null)?.use {
                buildList { while (it.moveToNext()) { val n = it.getString(1).orEmpty(); if (n.isNotBlank()) add(it.getString(0).orEmpty().ifBlank { n } to n) } }
            }
        }.getOrNull().orEmpty()
    }

    private fun lookupKeys(): List<String> {
        if (!canRead()) return emptyList()
        return runCatching {
            app.contentResolver.query(ContactsContract.Contacts.CONTENT_URI, arrayOf(ContactsContract.Contacts.LOOKUP_KEY), null, null, null)?.use {
                buildList { while (it.moveToNext()) it.getString(0)?.let(::add) }
            }
        }.getOrNull().orEmpty()
    }

    private fun tail(number: String) = number.filter(Char::isDigit).takeLast(9)

    private fun copySim(list: List<Pair<String, String>>): Pair<Int, Int> {
        val known = HashSet<String>()
        runCatching {
            app.contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)
                ?.use { while (it.moveToNext()) known += tail(it.getString(0).orEmpty()) }
        }
        var added = 0; var skipped = 0
        list.chunked(40).forEach { chunk ->
            val ops = ArrayList<ContentProviderOperation>()
            val before = added
            chunk.forEach { (name, number) ->
                if (!known.add(tail(number))) { skipped++; return@forEach }
                val at = ops.size
                ops += ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                    .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null).withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null).build()
                ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, at)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, name).build()
                ops += ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI).withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, at)
                    .withValue(ContactsContract.Data.MIMETYPE, ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE)
                    .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, number).build()
                added++
            }
            if (ops.isNotEmpty() && runCatching { app.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops) }.isFailure) added = before
        }
        return added to skipped
    }
}
