package pup.app.mimir.desktop

import pup.app.mimir.domain.*

import pup.app.mimir.domain.CpuLimit

/** Builds the CPU limit from the saved settings. Kept here because [Preferences] belongs to the desktop app. */
fun CpuLimit.Companion.from(prefs: Preferences) = CpuLimit(prefs.cpuThreads, prefs.lowPriority)
