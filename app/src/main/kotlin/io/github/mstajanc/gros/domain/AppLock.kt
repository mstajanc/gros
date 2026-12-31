package io.github.mstajanc.gros.domain

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class LockState {
    /** Nastavenie zámku sa ešte číta; nevykresľuje sa nič. */
    LOADING,

    /** Pred overením sa nevykreslí žiadny obsah appky. */
    LOCKED,
    UNLOCKED,
}

/**
 * Kedy je appka zamknutá: pri studenom štarte a po [TIMEOUT_MILLIS] na pozadí, ak je zámok zapnutý.
 * Pri systémovom výbere súboru (záloha, obrázok účtu) platí dlhší limit [EXTERNAL_TIMEOUT_MILLIS], aby
 * zámok neprerušil rozpracovanú prácu. Čistá logika bez Android API; overenie (BiometricPrompt) robí rozhranie.
 *
 * [elapsedMillis] musia byť hodiny, ktoré idú stále dopredu a nedajú sa v telefóne prestaviť.
 */
class AppLock(private val elapsedMillis: () -> Long) {

    private val _state = MutableStateFlow(LockState.LOADING)
    val state: StateFlow<LockState> = _state

    private var enabled: Boolean? = null
    private var backgroundSince: Long? = null
    private var externalActivity = false

    /** Hodnota nastavenia z DataStore. Prvé načítanie zodpovedá studenému štartu. */
    fun onEnabledChanged(value: Boolean) {
        val first = enabled == null
        enabled = value
        when {
            first -> _state.value = if (value) LockState.LOCKED else LockState.UNLOCKED
            // Vypnutie zámku odomkne; zapnutie (po úspešnom overení, G5) appku nezamyká.
            !value -> _state.value = LockState.UNLOCKED
        }
    }

    fun onBackground() {
        backgroundSince = elapsedMillis()
    }

    fun onForeground() {
        val since = backgroundSince
        val timeout = if (externalActivity) EXTERNAL_TIMEOUT_MILLIS else TIMEOUT_MILLIS
        backgroundSince = null
        externalActivity = false
        if (enabled == true && since != null && elapsedMillis() - since >= timeout) {
            _state.value = LockState.LOCKED
        }
    }

    /** Volá sa tesne pred otvorením systémového výberu (export a import zálohy, obrázok účtu). */
    fun beginExternalActivity() {
        externalActivity = true
    }

    /**
     * Volá sa po návrate z výberu obrázka. Ten sa otvára ako panel nad appkou, takže appka nemusí
     * prejsť cez pozadie a dlhší limit by inak ostal platiť aj pre najbližší skutočný odchod z nej.
     */
    fun endExternalActivity() {
        externalActivity = false
    }

    fun unlock() {
        if (_state.value == LockState.LOCKED) _state.value = LockState.UNLOCKED
    }

    private val _missingCredential = MutableStateFlow(false)

    /** Zámok je zapnutý, ale zariadenie nemá zámok obrazovky: appka sa otvorila bez overenia. */
    val missingCredential: StateFlow<Boolean> = _missingCredential

    /**
     * Odomknutie cez [authenticate]. Bez overenia sa appka otvorí jedine vtedy, keď používateľ zrušil
     * zámok obrazovky zariadenia ([deviceSecure] je `false`), aby sa nevymkol; ukáže sa upozornenie.
     * Pri inej prekážke ostáva zamknutá a overenie sa dá skúsiť znova.
     */
    fun requestUnlock(deviceSecure: Boolean, authenticate: () -> Unit) {
        if (deviceSecure) {
            authenticate()
            return
        }
        if (_state.value != LockState.LOCKED) return
        _missingCredential.value = true
        _state.value = LockState.UNLOCKED
    }

    fun dismissMissingCredential() {
        _missingCredential.value = false
    }

    companion object {
        const val TIMEOUT_MILLIS = 60_000L
        const val EXTERNAL_TIMEOUT_MILLIS = 5 * 60_000L
    }
}

/** Pripomienka zálohy na Prehľade (G8): po 30 dňoch od poslednej zálohy, bez nej od prvého spustenia (B12, G7). */
object BackupReminder {
    const val DAYS = 30L

    fun daysSince(lastBackupEpochDay: Long?, firstLaunchEpochDay: Long?, todayEpochDay: Long): Long? =
        (lastBackupEpochDay ?: firstLaunchEpochDay)?.let { todayEpochDay - it }

    fun shouldShow(enabled: Boolean, lastBackupEpochDay: Long?, firstLaunchEpochDay: Long?, todayEpochDay: Long): Boolean {
        if (!enabled) return false
        val days = daysSince(lastBackupEpochDay, firstLaunchEpochDay, todayEpochDay) ?: return false
        return days >= DAYS
    }
}
