package com.hamara.helper

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Stores and retrieves login credentials in app-private SharedPreferences.
 */
object CredentialStore {

    private const val PREFS_NAME = "credential_helper_prefs"
    private const val KEY_USERNAME = "username"
    private const val KEY_PASSWORD = "password"
    private const val LEGACY_KEY_USERNAME = "enc_username"
    private const val LEGACY_KEY_PASSWORD = "enc_password"

    data class Credentials(val username: String, val password: String)

    fun saveCredentials(context: Context, username: String, password: String) {
        val trimmedUser = username.trim()
        if (trimmedUser.isEmpty() || password.isEmpty()) return

        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_USERNAME, trimmedUser)
            .putString(KEY_PASSWORD, password)
            .remove(LEGACY_KEY_USERNAME)
            .remove(LEGACY_KEY_PASSWORD)
            .apply()
    }

    fun getCredentials(context: Context): Credentials? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val username = prefs.getString(KEY_USERNAME, null) ?: return null
        val password = prefs.getString(KEY_PASSWORD, null) ?: return null
        if (username.isEmpty() || password.isEmpty()) return null
        return Credentials(username, password)
    }

    fun getSavedUsername(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_USERNAME, null)?.takeIf { it.isNotEmpty() }
    }

    fun clearCredentials(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_USERNAME)
            .remove(KEY_PASSWORD)
            .remove(LEGACY_KEY_USERNAME)
            .remove(LEGACY_KEY_PASSWORD)
            .apply()
    }
}

/**
 * Locates username and password fields on the target app's login screen
 * and fills them with user-saved credentials without touching other screens.
 */
class CredentialAutofillHelper(
    private val targetPackage: String
) {

    companion object {
        private const val TAG = "CredentialAutofill"
        private const val FILL_COOLDOWN_MS = 3500L
    }

    private var lastFillTime = 0L

    fun tryFillCredentials(context: Context, rootNode: AccessibilityNodeInfo) {
        if (rootNode.packageName?.toString() != targetPackage) return

        val now = System.currentTimeMillis()
        if ((now - lastFillTime) < FILL_COOLDOWN_MS) return

        val credentials = CredentialStore.getCredentials(context) ?: return

        val editNodes = mutableListOf<AccessibilityNodeInfo>()
        collectVisibleEditableNodes(rootNode, editNodes)
        if (editNodes.size < 2) return

        val passwordIdx = editNodes.indexOfFirst { isPasswordField(it) }
        if (passwordIdx <= 0) return

        val usernameNode = (passwordIdx - 1 downTo 0)
            .map { editNodes[it] }
            .firstOrNull { !isPasswordField(it) }
            ?: return
        val passwordNode = editNodes[passwordIdx]

        var didFillAny = false

        if (isNodeEmpty(usernameNode)) {
            if (setNodeText(usernameNode, credentials.username)) {
                didFillAny = true
            }
        }

        if (isNodeEmpty(passwordNode)) {
            if (setNodeText(passwordNode, credentials.password)) {
                didFillAny = true
            }
        }

        if (didFillAny) {
            lastFillTime = now
            Log.d(TAG, "Auto-filled saved login credentials")
        }
    }

    private fun collectVisibleEditableNodes(
        node: AccessibilityNodeInfo?,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null) return

        val isEditableField = node.isEditable ||
            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
        if (isEditableField && node.isVisibleToUser && node.isEnabled) {
            out.add(node)
        }

        for (i in 0 until node.childCount) {
            collectVisibleEditableNodes(node.getChild(i), out)
        }
    }

    private fun isPasswordField(node: AccessibilityNodeInfo): Boolean {
        if (node.isPassword) return true

        val inputType = node.inputType
        if (inputType != 0) {
            val klass = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            if (klass == InputType.TYPE_CLASS_TEXT && (
                    variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                )
            ) {
                return true
            }
            if (klass == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            ) {
                return true
            }
        }

        val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString().orEmpty()
        } else {
            ""
        }
        val desc = node.contentDescription?.toString().orEmpty()
        return hint.contains("password", ignoreCase = true) ||
            hint.contains("पासवर्ड") ||
            desc.contains("password", ignoreCase = true) ||
            desc.contains("पासवर्ड")
    }

    private fun isNodeEmpty(node: AccessibilityNodeInfo): Boolean {
        val currentText = node.text?.toString().orEmpty()
        if (currentText.isEmpty()) return true
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText
    }

    private fun setNodeText(node: AccessibilityNodeInfo, value: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
            return true
        }
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }
}
