package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

object GoogleAuthHelper {
    private const val TAG = "Auth"

    fun attemptAutoSignIn(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onUnauthenticated: () -> Unit,
        scope: CoroutineScope
    ) {
        if (Firebase.auth.currentUser != null) {
            onAuthSuccess()
            return
        }
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onUnauthenticated()
            return
        }
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()
        scope.launch {
            try {
                val cred = credentialManager.getCredential(context, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onUnauthenticated()
                }
            } catch (_: Exception) {
                onUnauthenticated()
            }
        }
    }

    fun onGoogleSignInClicked(
        context: Context,
        credentialManager: CredentialManager,
        onAuthSuccess: () -> Unit,
        onAuthError: (String) -> Unit,
        scope: CoroutineScope,
        onAuthCancelled: () -> Unit = {}
    ) {
        val clientId = try {
            context.getString(R.string.default_web_client_id)
        } catch (_: Exception) {
            onAuthError("Falta configuración de Google Sign-In (default_web_client_id)")
            return
        }
        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()
        scope.launch {
            try {
                val activity = context as? Activity
                if (activity == null) {
                    onAuthError("Se requiere contexto de Activity para iniciar sesión")
                    return@launch
                }
                val cred = credentialManager.getCredential(activity, request).credential
                if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                    val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                    Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                    onAuthSuccess()
                } else {
                    onAuthError("Tipo de credencial inesperado")
                }
            } catch (e: GetCredentialCancellationException) {
                Log.w(TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
                onAuthCancelled()
            } catch (e: Exception) {
                Log.e(TAG, "Google Sign-In failed", e)
                onAuthError(e.localizedMessage ?: "No se pudo iniciar sesión con Google")
            }
        }
    }

    fun signOut(
        credentialManager: CredentialManager,
        scope: CoroutineScope,
        onSignOutComplete: () -> Unit = {}
    ) {
        scope.launch {
            withContext(NonCancellable) {
                try {
                    credentialManager.clearCredentialState(ClearCredentialStateRequest())
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to clear credential state: ${e.message}")
                } finally {
                    Firebase.auth.signOut()
                    onSignOutComplete()
                }
            }
        }
    }

    fun signInWithEmail(
        email: String,
        password: String,
        scope: CoroutineScope,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || password.isBlank()) {
            onError("Ingresa tu correo electrónico y contraseña.")
            return
        }
        scope.launch {
            try {
                Firebase.auth.signInWithEmailAndPassword(cleanEmail, password).await()
                onSuccess()
            } catch (e: Exception) {
                Log.e(TAG, "Email sign-in failed", e)
                onError(mapFirebaseAuthError(e))
            }
        }
    }

    fun registerWithEmail(
        email: String,
        password: String,
        scope: CoroutineScope,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank() || password.length < 6) {
            onError("Ingresa un correo válido y una contraseña de al menos 6 caracteres.")
            return
        }
        scope.launch {
            try {
                Firebase.auth.createUserWithEmailAndPassword(cleanEmail, password).await()
                onSuccess()
            } catch (e: Exception) {
                Log.e(TAG, "Email registration failed", e)
                onError(mapFirebaseAuthError(e))
            }
        }
    }

    fun sendPasswordReset(
        email: String,
        scope: CoroutineScope,
        onSuccess: (String) -> Unit,
        onError: (String) -> Unit
    ) {
        val cleanEmail = email.trim()
        if (cleanEmail.isBlank()) {
            onError("Escribe tu correo electrónico arriba para enviar el enlace de recuperación.")
            return
        }
        scope.launch {
            try {
                Firebase.auth.sendPasswordResetEmail(cleanEmail).await()
                onSuccess("Se envió un correo para restablecer la contraseña a $cleanEmail.")
            } catch (e: Exception) {
                Log.e(TAG, "Password reset failed", e)
                onError(mapFirebaseAuthError(e))
            }
        }
    }

    private fun mapFirebaseAuthError(e: Exception): String {
        val msg = e.localizedMessage.orEmpty()
        return when {
            msg.contains("INVALID_LOGIN_CREDENTIALS", true) ||
                msg.contains("wrong-password", true) ||
                msg.contains("password is invalid", true) ||
                msg.contains("supplied auth credential is incorrect", true) ->
                "Correo o contraseña incorrectos."
            msg.contains("user-not-found", true) || msg.contains("no user record", true) ->
                "No existe una cuenta registrada con ese correo."
            msg.contains("email-already-in-use", true) || msg.contains("already in use", true) ->
                "Ese correo ya está registrado. Cambia a Iniciar sesión."
            msg.contains("badly formatted", true) || msg.contains("invalid-email", true) ->
                "El formato del correo electrónico no es válido."
            msg.contains("weak-password", true) || msg.contains("at least 6 characters", true) ->
                "La contraseña debe tener al menos 6 caracteres."
            msg.contains("operation-not-allowed", true) ->
                "Activa 'Correo electrónico/Contraseña' en Firebase Console → Authentication → Sign-in method."
            msg.contains("network", true) ->
                "Sin conexión a internet para autenticar."
            else -> msg.ifBlank { "No se pudo completar la autenticación." }
        }
    }
}
