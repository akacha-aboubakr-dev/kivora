package com.kivora.tv.ui.screens

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import com.kivora.tv.R
import com.kivora.tv.ServiceLocator
import com.kivora.tv.ui.components.PinDialog

/** Parental-control gate: runs [run] immediately, or after the right PIN when the item is locked. */
class LockGate {
    var pending by mutableStateOf<(() -> Unit)?>(null)
    fun run(locked: Boolean, action: () -> Unit) {
        if (!locked || ServiceLocator.prefs.pin.value.isBlank()) action() else pending = action
    }
    @Composable
    fun Dialog() {
        val p = pending ?: return
        PinDialog(stringResource(R.string.enter_pin), { pending = null }) { pin ->
            if (ServiceLocator.repo.checkPin(pin)) { pending = null; p(); true } else false
        }
    }
}

@Composable fun rememberLockGate() = remember { LockGate() }
