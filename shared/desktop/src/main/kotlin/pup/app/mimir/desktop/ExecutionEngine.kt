package pup.app.mimir.desktop

import pup.app.mimir.domain.RomStore

/** Builds the shared engine with desktop's file store. The engine itself lives in core. */
fun ExecutionEngine(runtime: RuntimeBundle, state: AppStorage, store: RomStore = LocalRomStore()) =
    pup.app.mimir.domain.ExecutionEngine(runtime, state, store)
