package com.kolammaster.android

import org.junit.Assert.assertEquals
import org.junit.Test

class StartupRoutingTest {
    @Test
    fun freshInstallationShowsLanguageSelection() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = null,
                initialAssetSetupComplete = false,
                initialAuthComplete = false,
                hasAccount = false,
                isGuestAccount = false
            )
        )

        assertEquals(StartupDestination.ChooseLanguage, destination)
    }

    @Test
    fun returningGoogleAccountOpensAppDirectly() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "English",
                initialAssetSetupComplete = true,
                initialAuthComplete = true,
                hasAccount = true,
                isGuestAccount = false
            )
        )

        assertEquals(StartupDestination.Opening, destination)
    }

    @Test
    fun returningGuestAccountOpensAppDirectly() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "Tamil",
                initialAssetSetupComplete = true,
                initialAuthComplete = true,
                hasAccount = true,
                isGuestAccount = true
            )
        )

        assertEquals(StartupDestination.Opening, destination)
    }

    @Test
    fun guestWithIncompleteAssetSetupContinuesAssetSetup() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "Hindi",
                initialAssetSetupComplete = false,
                initialAuthComplete = true,
                hasAccount = true,
                isGuestAccount = true
            )
        )

        assertEquals(StartupDestination.DownloadingAssets, destination)
    }

    @Test
    fun googleWithIncompleteAssetSetupContinuesAssetSetup() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "Kannada",
                initialAssetSetupComplete = false,
                initialAuthComplete = false,
                hasAccount = true,
                isGuestAccount = false
            )
        )

        assertEquals(StartupDestination.DownloadingAssets, destination)
    }

    @Test
    fun unfinishedFirstInstallStillShowsSignIn() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "English",
                initialAssetSetupComplete = false,
                initialAuthComplete = false,
                hasAccount = false,
                isGuestAccount = false
            )
        )

        assertEquals(StartupDestination.SignInInvitation, destination)
    }

    @Test
    fun staleChooseLanguageCannotOverrideCompletedSetup() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "English",
                initialAssetSetupComplete = true,
                initialAuthComplete = true,
                hasAccount = true,
                isGuestAccount = false
            )
        )

        assertEquals(StartupDestination.Opening, destination)
    }

    @Test
    fun returningGuestWithIncompleteAuthPreferenceOpensAppDirectly() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "English",
                initialAssetSetupComplete = true,
                initialAuthComplete = false,
                hasAccount = true,
                isGuestAccount = true
            )
        )

        assertEquals(StartupDestination.Opening, destination)
    }

    @Test
    fun unresolvedSupabaseRestorationUsesSafeStartupRecovery() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "Tamil",
                initialAssetSetupComplete = true,
                initialAuthComplete = true,
                hasAccount = false,
                isGuestAccount = false,
                authResolutionFailed = true
            )
        )

        assertEquals(StartupDestination.StartupRecovery, destination)
    }

    @Test
    fun pendingNotificationPermissionResumesOnboardingAfterRecreation() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "Hindi",
                initialAssetSetupComplete = false,
                initialAuthComplete = true,
                hasAccount = true,
                isGuestAccount = true,
                notificationPermissionPending = true
            )
        )

        assertEquals(StartupDestination.SignInInvitation, destination)
    }

    @Test
    fun completedOnboardingWithNullAccountUsesStartupRecovery() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = "English",
                initialAssetSetupComplete = true,
                initialAuthComplete = true,
                hasAccount = false,
                isGuestAccount = false
            )
        )

        assertEquals(StartupDestination.StartupRecovery, destination)
    }

    @Test
    fun completedOnboardingWithNullAccountAndNoLanguageUsesRecovery() {
        val destination = resolveStartupDestination(
            StartupPersistenceState(
                savedLanguage = null,
                initialAssetSetupComplete = true,
                initialAuthComplete = true,
                hasAccount = false,
                isGuestAccount = false
            )
        )

        assertEquals(StartupDestination.StartupRecovery, destination)
    }
}
