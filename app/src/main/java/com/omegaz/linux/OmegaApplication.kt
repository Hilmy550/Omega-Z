// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux

import android.app.Application
import com.google.android.material.color.DynamicColors
import com.omegaz.linux.container.ArchInstaller
import com.omegaz.linux.container.ContainerPaths
import com.omegaz.linux.container.SessionManager

/**
 * Application entry point enabling Android Material You dynamic colors across Views/Activities
 * (such as AVNC and Termux:X11) while guarding the `:xserver` helper process from initializing container state.
 */
class OmegaApplication : Application() {
    lateinit var paths: ContainerPaths
        private set

    lateinit var installer: ArchInstaller
        private set

    lateinit var sessions: SessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        DynamicColors.applyToActivitiesIfAvailable(this)
        if (getProcessName() != packageName) return

        paths = ContainerPaths(this).apply { ensureBaseDirs() }
        installer = ArchInstaller(this, paths)
        sessions = SessionManager(this, paths)
    }
}
