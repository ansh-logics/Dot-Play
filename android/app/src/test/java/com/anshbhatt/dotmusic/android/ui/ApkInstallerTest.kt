package com.anshbhatt.dotmusic.android.ui

import com.anshbhatt.dotmusic.android.data.ApkInstaller
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ApkInstallerTest {
    @Test fun githubReleaseIsTrusted() =
        assertTrue(ApkInstaller.isTrustedUrl("https://github.com/ansh-logics/Dot-Play/releases/download/android-v1.0.0/dot-music.apk"))

    @Test fun githubFileHostIsTrusted() =
        assertTrue(ApkInstaller.isTrustedUrl("https://objects.githubusercontent.com/github-production-release-asset/x"))

    @Test fun plainHttpIsRejected() =
        assertFalse(ApkInstaller.isTrustedUrl("http://github.com/x.apk"))

    @Test fun otherHostIsRejected() =
        assertFalse(ApkInstaller.isTrustedUrl("https://github.com.evil.example/x.apk"))
}
