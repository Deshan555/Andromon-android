// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

/**
 * How the app names its own build (Settings › About, Tools, update prompts, bug reports):
 * "build 13 · 3f2a9c1e", plus " + local changes" when it was built with uncommitted changes. The commit
 * comes from git when the app is built (app/build.gradle.kts), so a development build says which code
 * it runs even when the version and build number weren't raised.
 */
internal object AppVersion {
    val build: String
        get() = "build ${BuildConfig.BUILD_NUMBER}" +
            (if (BuildConfig.GIT_COMMIT.isNotEmpty()) " · ${BuildConfig.GIT_COMMIT}" + (if (BuildConfig.GIT_DIRTY) " + local changes" else "") else "")
}
