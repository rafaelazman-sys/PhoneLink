package com.example.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import com.example.KlicLinkContainer
import com.example.model.CallDirection
import com.example.model.CallRecord
import com.example.model.SyncStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

class CallLogRepository(private val context: Context) {

    fun hasCallLogPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALL_LOG) ==
            PackageManager.PERMISSION_GRANTED

    fun hasContactsPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    suspend fun fetchRecentCalls(
        limit: Int = 80,
        syncedIds: Set<String> = emptySet()
    ): List<CallRecord> = withContext(Dispatchers.IO) {
        if (!hasCallLogPermission()) return@withContext emptyList()

        val result = mutableListOf<CallRecord>()
        val projection = arrayOf(
            CallLog.Calls._ID,
            CallLog.Calls.NUMBER,
            CallLog.Calls.CACHED_NAME,
            CallLog.Calls.TYPE,
            CallLog.Calls.DATE,
            CallLog.Calls.DURATION
        )

        try {
            context.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                projection,
                null,
                null,
                "${CallLog.Calls.DATE} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(CallLog.Calls._ID)
                val numCol = cursor.getColumnIndexOrThrow(CallLog.Calls.NUMBER)
                val nameCol = cursor.getColumnIndexOrThrow(CallLog.Calls.CACHED_NAME)
                val typeCol = cursor.getColumnIndexOrThrow(CallLog.Calls.TYPE)
                val dateCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DATE)
                val durCol = cursor.getColumnIndexOrThrow(CallLog.Calls.DURATION)

                val str = KlicLinkContainer.currentStrings()
                while (cursor.moveToNext() && result.size < limit) {
                    val rawId = cursor.getString(idCol) ?: continue
                    val rawNumber = cursor.getString(numCol)?.takeIf { it.isNotBlank() }
                    val number = rawNumber ?: str.hiddenNumber
                    val cachedName = cursor.getString(nameCol)?.takeIf { it.isNotBlank() }
                    val rawType = cursor.getInt(typeCol)
                    val dateMs = cursor.getLong(dateCol)
                    val durationSec = cursor.getInt(durCol)

                    val direction = when (rawType) {
                        CallLog.Calls.INCOMING_TYPE -> CallDirection.INCOMING
                        CallLog.Calls.OUTGOING_TYPE -> CallDirection.OUTGOING
                        CallLog.Calls.MISSED_TYPE,
                        CallLog.Calls.REJECTED_TYPE -> CallDirection.MISSED
                        else -> continue
                    }

                    val resolvedName = cachedName
                        ?: rawNumber?.let { lookupContactName(it) }
                        ?: str.unknownCaller
                    val tsSec = dateMs / 1000L
                    val recordId = "${tsSec}_$rawId"

                    result.add(
                        CallRecord(
                            id = recordId,
                            number = number,
                            callerName = resolvedName,
                            direction = direction,
                            timestampSec = tsSec,
                            durationSec = durationSec,
                            syncStatus = if (syncedIds.contains(recordId)) SyncStatus.SYNCED else SyncStatus.PENDING
                        )
                    )
                }
            }
        } catch (_: SecurityException) {
            return@withContext emptyList()
        }

        result
    }

    suspend fun resolveCallerName(phoneNumber: String): String = withContext(Dispatchers.IO) {
        val clean = phoneNumber.trim()
        val str = KlicLinkContainer.currentStrings()
        if (clean.isBlank()) return@withContext str.unknownCaller
        lookupContactName(clean)?.takeIf { it.isNotBlank() } ?: str.unknownCaller
    }

    private fun lookupContactName(phoneNumber: String): String? {
        if (!hasContactsPermission() || phoneNumber.isBlank()) {
            return null
        }
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun observeCallLogChanges(): Flow<Unit> = callbackFlow {
        if (!hasCallLogPermission()) {
            close()
            return@callbackFlow
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                trySend(Unit)
            }
        }
        try {
            context.contentResolver.registerContentObserver(
                CallLog.Calls.CONTENT_URI,
                true,
                observer
            )
        } catch (_: SecurityException) {
            close()
            return@callbackFlow
        }
        awaitClose {
            context.contentResolver.unregisterContentObserver(observer)
        }
    }
}
