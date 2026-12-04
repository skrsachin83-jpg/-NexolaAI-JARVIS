package ai.nexola.jarvis

import android.os.Handler
import android.os.Looper
import java.util.concurrent.CopyOnWriteArrayList

data class OrbSnapshot(
    val state: OrbState = OrbState.IDLE,
    val mood: OrbMood = OrbMood.CALM,
    val avatar: Avatar = Avatar.JARVIS,
    val avatarVisualActive: Boolean = false,
    val level: Float = 0f,
    val bootNonce: Int = 0,
    val idleSince: Long = System.currentTimeMillis()
)

/** wide = true gives a bigger card (used for replies and news). */
data class HoloData(
    val title: String,
    val big: String? = null,
    val small: String? = null,
    val wide: Boolean = false
)

/**
 * Single source of truth. Every orb (in app, over other apps, lock screen) reads
 * [snap] on each frame, so they always look the same and stay in sync.
 */
object OrbStateHolder {

    interface HoloListener { fun onHolo(h: HoloData) }
    interface StateListener { fun onOrbStateChanged(state: OrbState) }

    @Volatile
    var snap: OrbSnapshot = OrbSnapshot()
        private set

    private val main = Handler(Looper.getMainLooper())
    private val holoListeners = CopyOnWriteArrayList<HoloListener>()
    private val stateListeners = CopyOnWriteArrayList<StateListener>()

    @Synchronized
    private fun edit(f: (OrbSnapshot) -> OrbSnapshot) {
        snap = f(snap)
    }

    fun setState(s: OrbState) {
        val changed = synchronized(this) {
            if (snap.state == s) false else {
                edit { it.copy(state = s, idleSince = if (s == OrbState.IDLE) System.currentTimeMillis() else it.idleSince) }
                true
            }
        }
        if (changed) main.post { stateListeners.forEach { it.onOrbStateChanged(s) } }
    }

    fun setMood(m: OrbMood) = edit { it.copy(mood = m) }

    /** Preserve selected persona state without rendering character faces in the reactor. */
    fun setAvatar(a: Avatar, visualActive: Boolean = false, explicitSwitch: Boolean = false) {
        if (snap.state != OrbState.IDLE && !explicitSwitch && snap.avatar != a) return
        edit { it.copy(avatar = a, avatarVisualActive = visualActive) }
    }

    fun setLevel(l: Float) = edit { it.copy(level = l.coerceIn(0f, 1f)) }

    fun requestBoot() = edit { it.copy(bootNonce = it.bootNonce + 1) }

    fun postHolo(h: HoloData) {
        main.post { holoListeners.forEach { it.onHolo(h) } }
    }

    fun addStateListener(l: StateListener) { if (!stateListeners.contains(l)) stateListeners.add(l) }
    fun removeStateListener(l: StateListener) { stateListeners.remove(l) }

    fun addHoloListener(l: HoloListener) {
        if (!holoListeners.contains(l)) holoListeners.add(l)
    }

    fun removeHoloListener(l: HoloListener) {
        holoListeners.remove(l)
    }
}
