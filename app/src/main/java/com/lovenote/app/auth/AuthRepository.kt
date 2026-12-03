package com.lovenote.app.auth

import android.content.Context
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthRecentLoginRequiredException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

class AuthRepository(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val db: FirebaseFirestore = FirebaseFirestore.getInstance(),
) {
    val currentUser: FirebaseUser? get() = auth.currentUser

    suspend fun signInWithGoogle(activityContext: Context): FirebaseUser {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(webClientId(activityContext))
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val response = CredentialManager.create(activityContext)
            .getCredential(activityContext, request)
        val idToken = GoogleIdTokenCredential.createFrom(response.credential.data).idToken
        val user = auth.signInWithCredential(GoogleAuthProvider.getCredential(idToken, null))
            .await().user ?: error("Sign-in returned no user")
        db.collection("users").document(user.uid).set(
            mapOf(
                "displayName" to (user.displayName ?: ""),
                "photoUrl" to (user.photoUrl?.toString() ?: ""),
            ),
            SetOptions.merge(),
        ).await()
        return user
    }

    /**
     * Permanently deletes the account: all shared couple data (messages,
     * notes, answers, events, …), the pairing, the user profile, local caches,
     * and finally the Firebase sign-in itself.
     *
     * Nothing is erased until a fresh sign-in has succeeded, so a cancelled
     * or failed re-authentication cannot leave the account without its data.
     */
    suspend fun deleteAccount(activityContext: Context) {
        val user = auth.currentUser ?: return
        val uid = user.uid

        reauthenticate(activityContext, user)

        val coupleId = db.collection("users").document(uid)
            .get().await().getString("coupleId")
        if (coupleId != null) {
            val coupleRef = db.collection("couples").document(coupleId)
            // Remove the invite lookup if the couple was still waiting.
            coupleRef.get().await().getString("inviteCode")?.let { code ->
                runCatching { db.collection("invites").document(code).delete().await() }
            }
            // Everything below the couple goes first: the security rules only
            // let a member touch couple data while the couple document exists.
            // If any collection fails, the exception stops the deletion before
            // the couple document is removed, so the user can simply retry.
            // The fixed call document can be absent while its ICE subcollections still exist.
            val call = coupleRef.collection("call").document("current")
            for (child in NESTED_COLLECTIONS.getValue("call")) {
                deleteCollection(call.collection(child), emptyList())
            }
            for (sub in COUPLE_COLLECTIONS) {
                val children = if (sub == "call") emptyList() else NESTED_COLLECTIONS[sub].orEmpty()
                deleteCollection(coupleRef.collection(sub), children)
            }
            coupleRef.delete().await()
        }
        db.collection("users").document(uid).delete().await()

        try {
            user.delete().await()
        } catch (_: FirebaseAuthRecentLoginRequiredException) {
            // Firebase requires a fresh sign-in before account deletion.
            reauthenticate(activityContext, user)
            user.delete().await()
        }

        // Local traces: cached widget note, notification bookkeeping, credentials.
        activityContext.getSharedPreferences("note_widget_cache", Context.MODE_PRIVATE)
            .edit().clear().apply()
        activityContext.getSharedPreferences("notify_state", Context.MODE_PRIVATE)
            .edit().clear().apply()
        runCatching {
            CredentialManager.create(activityContext)
                .clearCredentialState(ClearCredentialStateRequest())
        }
    }

    /** Deletes every document in [collection], and its [nested] sub-collections. */
    private suspend fun deleteCollection(collection: CollectionReference, nested: List<String>) {
        while (true) {
            val page = collection.limit(DELETE_PAGE_SIZE).get().await()
            if (page.isEmpty) break
            val batch = db.batch()
            page.documents.forEach { document ->
                for (child in nested) {
                    deleteCollection(document.reference.collection(child), emptyList())
                }
                batch.delete(document.reference)
            }
            batch.commit().await()
        }
    }

    private suspend fun reauthenticate(activityContext: Context, user: FirebaseUser) {
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(webClientId(activityContext))
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val response = CredentialManager.create(activityContext)
            .getCredential(activityContext, request)
        val idToken = GoogleIdTokenCredential.createFrom(response.credential.data).idToken
        user.reauthenticate(GoogleAuthProvider.getCredential(idToken, null)).await()
    }

    // default_web_client_id is generated by the google-services plugin; resolve it
    // at runtime so the app compiles before google-services.json exists.
    private fun webClientId(context: Context): String {
        val resId = context.resources.getIdentifier(
            "default_web_client_id", "string", context.packageName,
        )
        require(resId != 0) { "Firebase is not configured yet (google-services.json missing)" }
        return context.getString(resId)
    }

    private companion object {
        const val DELETE_PAGE_SIZE = 200L

        /**
         * Every collection below a couple document. Account deletion has to
         * cover all of them, otherwise the leftovers stay in Firestore forever
         * (the rules keep them private to the couple, which no longer exists).
         * scripts/check_couple_collections.py fails the build if the app or the
         * web client writes to a collection that is missing here.
         *
         * "quiz" and "roulette" are no longer written by the app, but accounts
         * created before the games were removed may still hold those documents.
         */
        val COUPLE_COLLECTIONS = listOf(
            "messages", "notes", "daily", "quiz", "events", "todos", "memories", "state",
            "call", "roulette", "pings", "timeCapsules", "soundtrack", "voiceLetters",
            "stories", "rituals",
        )

        /** Sub-collections of the documents in a couple collection. */
        val NESTED_COLLECTIONS = mapOf(
            "rituals" to listOf("logs"),
            "call" to listOf("callerCandidates", "calleeCandidates"),
        )
    }
}
