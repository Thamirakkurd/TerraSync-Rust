package com.terrasync.app

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import java.util.Calendar

/** One crew member's last shared position in a folder. */
data class TeamMemberPosition(
    val layerId: String,
    val uid: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val accuracyM: Float,
    val updatedAtMs: Long,
    val sharing: Boolean
)

/** Someone who opened a cloud folder on their phone (the owner grants live-location viewing from this list). */
data class TeamMember(val uid: String, val name: String, val lastOpenAtMs: Long)

/**
 * Firestore side of live team positions.
 *
 * - `layers/{id}/live/{uid}`: each crew member's position, written by that member about once a
 *   minute while sharing; read by the folder owner and the users in `liveViewers`.
 * - `layers/{id}/members/{uid}`: who has the folder, so the owner can pick viewers.
 * - `layers/{id}.liveViewers`: uids the owner allowed to see the team.
 */
object LiveTeam {

    private fun db(): FirebaseFirestore? = runCatching { FirebaseFirestore.getInstance() }.getOrNull()

    fun currentUid(): String? = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull()

    /** Name shown to the owner: the operator name, or the phone model and id. */
    fun myDisplayName(ctx: Context): String =
        DevicePrefs.getCustomName(ctx).trim().ifBlank { DevicePrefs.getDeviceStamp(ctx) }

    /** True inside the working hours set in Settings (start == end means all day). */
    fun isWithinWorkHours(ctx: Context, nowMs: Long = System.currentTimeMillis()): Boolean {
        val start = DevicePrefs.getWorkStartMinutes(ctx)
        val end = DevicePrefs.getWorkEndMinutes(ctx)
        if (start == end) return true
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val m = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (start < end) m in start until end else m >= start || m < end
    }

    /** Epoch millis of the current shift's end time (or +12h when start == end). */
    fun nextWorkEndEpochMs(ctx: Context, nowMs: Long = System.currentTimeMillis()): Long {
        val start = DevicePrefs.getWorkStartMinutes(ctx)
        val end = DevicePrefs.getWorkEndMinutes(ctx)
        if (start == end) return nowMs + 12L * 3600_000L
        val cal = Calendar.getInstance().apply { timeInMillis = nowMs }
        val currentMinutes = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        cal.set(Calendar.HOUR_OF_DAY, end / 60)
        cal.set(Calendar.MINUTE, end % 60)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (start < end) {
            if (cal.timeInMillis <= nowMs) cal.add(Calendar.DAY_OF_YEAR, 1)
        } else {
            if (currentMinutes >= start) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            } else if (cal.timeInMillis <= nowMs) {
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
        return cal.timeInMillis
    }

    fun publishPosition(ctx: Context, layerIds: Collection<String>, lat: Double, lng: Double, accuracyM: Float) {
        val db = db() ?: return
        val uid = currentUid() ?: return
        if (layerIds.isEmpty()) return
        val data = hashMapOf<String, Any>(
            "uid" to uid,
            "name" to myDisplayName(ctx),
            "lat" to lat,
            "lng" to lng,
            "acc" to accuracyM.toDouble(),
            "clientAt" to System.currentTimeMillis(),
            "updatedAt" to FieldValue.serverTimestamp(),
            "sharing" to true
        )
        for (id in layerIds) {
            runCatching {
                db.collection("layers").document(id).collection("live").document(uid).set(data, SetOptions.merge())
            }
        }
    }

    /** Marks this member as no longer sharing (the owner sees "Not sharing" with the last time). */
    fun markStopped(layerIds: Collection<String>) {
        val db = db() ?: return
        val uid = currentUid() ?: return
        val data = hashMapOf<String, Any>("sharing" to false, "stoppedAt" to FieldValue.serverTimestamp())
        for (id in layerIds) {
            runCatching {
                db.collection("layers").document(id).collection("live").document(uid).set(data, SetOptions.merge())
            }
        }
    }

    /** Adds this phone to the folder's member list (once per folder, uid and name). */
    fun registerMember(ctx: Context, layerId: String) {
        val db = db() ?: return
        val uid = currentUid() ?: return
        val name = myDisplayName(ctx)
        val key = "$layerId|$uid|$name"
        if (key in DevicePrefs.getRegisteredMemberKeys(ctx)) return
        val data = hashMapOf<String, Any>(
            "uid" to uid,
            "name" to name,
            "deviceId" to DevicePrefs.getDeviceId(ctx),
            "lastOpenAt" to FieldValue.serverTimestamp()
        )
        runCatching {
            db.collection("layers").document(layerId).collection("members").document(uid)
                .set(data, SetOptions.merge())
                .addOnSuccessListener { DevicePrefs.addRegisteredMemberKey(ctx, key) }
        }
    }

    fun listenPositions(layerId: String, onUpdate: (List<TeamMemberPosition>) -> Unit, onError: (String) -> Unit): ListenerRegistration? {
        val db = db() ?: return null
        return runCatching {
            db.collection("layers").document(layerId).collection("live")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        onError(err.message ?: "Could not load team locations")
                        return@addSnapshotListener
                    }
                    val out = snap?.documents.orEmpty().mapNotNull { parsePosition(layerId, it) }
                    onUpdate(out)
                }
        }.getOrNull()
    }

    fun loadMembers(layerId: String, onDone: (List<TeamMember>?, String?) -> Unit) {
        val db = db() ?: return onDone(null, "Cloud is not available")
        runCatching {
            db.collection("layers").document(layerId).collection("members").get()
                .addOnSuccessListener { snap ->
                    onDone(
                        snap.documents.map { d ->
                            TeamMember(
                                uid = d.id,
                                name = d.getString("name").orEmpty().ifBlank { "Unknown" },
                                lastOpenAtMs = timeMs(d, "lastOpenAt", null)
                            )
                        },
                        null
                    )
                }
                .addOnFailureListener { e -> onDone(null, e.message ?: "Could not load members") }
        }.onFailure { onDone(null, it.message) }
    }

    fun setViewer(layerId: String, uid: String, allowed: Boolean, onDone: (Boolean, String?) -> Unit) {
        val db = db() ?: return onDone(false, "Cloud is not available")
        val op = if (allowed) FieldValue.arrayUnion(uid) else FieldValue.arrayRemove(uid)
        runCatching {
            db.collection("layers").document(layerId).update("liveViewers", op)
                .addOnSuccessListener { onDone(true, null) }
                .addOnFailureListener { e -> onDone(false, e.message) }
        }.onFailure { onDone(false, it.message) }
    }

    private fun parsePosition(layerId: String, d: DocumentSnapshot): TeamMemberPosition? {
        val lat = d.getDouble("lat") ?: return null
        val lng = d.getDouble("lng") ?: return null
        if (!lat.isFinite() || !lng.isFinite()) return null
        return TeamMemberPosition(
            layerId = layerId,
            uid = d.id,
            name = d.getString("name").orEmpty().ifBlank { "Crew" },
            lat = lat,
            lng = lng,
            accuracyM = (d.getDouble("acc") ?: 0.0).toFloat(),
            updatedAtMs = timeMs(d, "updatedAt", "clientAt"),
            sharing = d.getBoolean("sharing") ?: true
        )
    }

    private fun timeMs(d: DocumentSnapshot, tsField: String, fallbackLongField: String?): Long {
        val ts = runCatching {
            d.getTimestamp(tsField, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        }.getOrNull()
        if (ts != null) return ts.toDate().time
        return fallbackLongField?.let { d.getLong(it) } ?: 0L
    }
}
