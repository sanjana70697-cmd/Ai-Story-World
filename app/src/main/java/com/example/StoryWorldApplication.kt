package com.example

import android.app.Application
import android.util.Log
import com.example.firebase.ensureFirebaseInitialized

class StoryWorldApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        val firebaseReady = ensureFirebaseInitialized(this)
        if (!firebaseReady) {
            Log.w(
                TAG,
                "FirebaseApp was not initialized on startup. Verify app/google-services.json is included in this build."
            )
        }
    }

    private companion object {
        const val TAG = "StoryWorldApp"
    }
}
