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
 * Forcefully maintains saved username and password values on the target app's
 * login screen while the helper is active.
 */
class CredentialAutofillHelper(
    private val targetPackage: String
) {

    companion object {
        private const val TAG = "CredentialAutofill"
        private const val SCAN_THROTTLE_MS = 250L
        private const val WRITE_COOLDOWN_MS = 600L
        private const val MAX_EMPTY_AFTER_WRITE = 2

        private val USERNAME_KEYWORDS = listOf(
            "user", "username", "login", "id", "email", "mobile", "phone", "employee", "code",
            "यूज़र", "यूजर", "आईडी", "नाम"
        )
        private val PASSWORD_KEYWORDS = listOf("password", "पासवर्ड")
        private val LOGOUT_KEYWORDS = listOf("logout", "log out", "sign out", "लॉग आउट", "लॉगआउट")
        private const val MAX_LOGOUT_LABEL_LENGTH = 24
    }

    private var lastScanTime = 0L
    private var lastUsernameWriteTime = 0L
    private var lastPasswordWriteTime = 0L
    private var lastEnforcedPassword: String? = null
    private var consecutiveEmptyAfterPasswordWrite = 0

    fun tryFillCredentials(context: Context, rootNode: AccessibilityNodeInfo) {
        if (rootNode.packageName?.toString() != targetPackage) return

        val now = System.currentTimeMillis()
        if ((now - lastScanTime) < SCAN_THROTTLE_MS) return
        lastScanTime = now

        val editNodes = mutableListOf<AccessibilityNodeInfo>()
        try {
            collectVisibleEditableNodes(rootNode, rootNode, editNodes)

            val passwordIndices = editNodes.indices.filter { isPasswordField(editNodes[it]) }
            // Strictly match login screens (exactly 1 password field with a preceding input).
            // Avoids overwriting Change Password / Reset Password / Signup forms.
            if (passwordIndices.size != 1 || passwordIndices[0] <= 0) {
                resetScreenState()
                return
            }

            val passwordIdx = passwordIndices[0]
            val passwordNode = editNodes[passwordIdx]
            val usernameNode = findUsernameNode(editNodes, passwordIdx) ?: run {
                resetScreenState()
                return
            }

            // Extra guard: if a Logout/Sign Out control is visible, user is already logged in.
            if (hasLogoutControl(rootNode, rootNode)) {
                resetScreenState()
                return
            }

            val credentials = CredentialStore.getCredentials(context) ?: return

            enforceUsername(usernameNode, credentials.username, now)
            enforcePassword(passwordNode, credentials.password, now)
        } finally {
            recycleNodes(editNodes)
        }
    }

    private fun resetScreenState() {
        lastEnforcedPassword = null
        consecutiveEmptyAfterPasswordWrite = 0
        lastUsernameWriteTime = 0L
        lastPasswordWriteTime = 0L
    }

    private fun enforceUsername(
        node: AccessibilityNodeInfo,
        expectedUsername: String,
        now: Long
    ) {
        if ((now - lastUsernameWriteTime) < WRITE_COOLDOWN_MS) return

        val currentText = getEffectiveText(node)
        if (currentText == expectedUsername) return

        val hadExistingText = currentText.isNotEmpty()
        if (forceSetNodeText(node, expectedUsername, clearFirst = hadExistingText)) {
            lastUsernameWriteTime = now
            Log.d(TAG, "Enforced saved username")
        }
    }

    private fun enforcePassword(
        node: AccessibilityNodeInfo,
        expectedPassword: String,
        now: Long
    ) {
        if ((now - lastPasswordWriteTime) < WRITE_COOLDOWN_MS) return

        val currentText = getEffectiveText(node)
        if (currentText.isNotEmpty()) {
            consecutiveEmptyAfterPasswordWrite = 0
        }

        val passwordChangedOrUnseen = lastEnforcedPassword != expectedPassword
        val shouldReplace = when {
            // Always replace on first sighting of this login screen or after saved password changed.
            passwordChangedOrUnseen -> true
            // Stop tight-looping if this WebView never exposes password text after repeated writes.
            currentText.isEmpty() && consecutiveEmptyAfterPasswordWrite >= MAX_EMPTY_AFTER_WRITE -> false
            // Empty or placeholder means the password was cleared or reset.
            currentText.isEmpty() -> true
            // Unmasked text exposed and differs from expected.
            !isAllMaskChars(currentText) -> currentText != expectedPassword
            // Masked text with a different length means someone added/removed characters.
            else -> currentText.length != expectedPassword.length
        }

        if (!shouldReplace) return

        val hadExistingText = currentText.isNotEmpty()
        if (forceSetNodeText(node, expectedPassword, clearFirst = hadExistingText)) {
            lastPasswordWriteTime = now
            if (passwordChangedOrUnseen) {
                consecutiveEmptyAfterPasswordWrite = 1
            } else if (currentText.isEmpty()) {
                consecutiveEmptyAfterPasswordWrite += 1
            }
            lastEnforcedPassword = expectedPassword
            Log.d(TAG, "Enforced saved password")
        }
    }

    private fun findUsernameNode(
        editNodes: List<AccessibilityNodeInfo>,
        passwordIdx: Int
    ): AccessibilityNodeInfo? {
        val candidates = (passwordIdx - 1 downTo 0)
            .map { editNodes[it] }
            .filter { !isPasswordField(it) }
        if (candidates.isEmpty()) return null

        val keywordMatch = candidates.firstOrNull { node ->
            val hint = getHintText(node)
            val desc = node.contentDescription?.toString().orEmpty()
            USERNAME_KEYWORDS.any { kw ->
                hint.contains(kw, ignoreCase = true) || desc.contains(kw, ignoreCase = true)
            }
        }
        return keywordMatch ?: candidates.first()
    }

    private fun collectVisibleEditableNodes(
        node: AccessibilityNodeInfo?,
        rootNode: AccessibilityNodeInfo,
        out: MutableList<AccessibilityNodeInfo>
    ) {
        if (node == null) return

        val isEditableField = node.isEditable ||
            node.className?.toString()?.contains("EditText", ignoreCase = true) == true
        val keepNode = isEditableField && node.isVisibleToUser && node.isEnabled
        if (keepNode) {
            out.add(node)
        }

        val count = node.childCount
        for (i in 0 until count) {
            collectVisibleEditableNodes(node.getChild(i), rootNode, out)
        }

        if (!keepNode && node !== rootNode) {
            recycleSafely(node)
        }
    }

    private fun hasLogoutControl(
        node: AccessibilityNodeInfo?,
        rootNode: AccessibilityNodeInfo
    ): Boolean {
        if (node == null) return false

        if (node.isVisibleToUser) {
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val matchesText = text.length in 1..MAX_LOGOUT_LABEL_LENGTH &&
                LOGOUT_KEYWORDS.any { kw -> text.contains(kw, ignoreCase = true) }
            val matchesDesc = desc.length in 1..MAX_LOGOUT_LABEL_LENGTH &&
                LOGOUT_KEYWORDS.any { kw -> desc.contains(kw, ignoreCase = true) }
            if (matchesText || matchesDesc) {
                if (node !== rootNode) recycleSafely(node)
                return true
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (hasLogoutControl(node.getChild(i), rootNode)) {
                if (node !== rootNode) recycleSafely(node)
                return true
            }
        }

        if (node !== rootNode) recycleSafely(node)
        return false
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

        val hint = getHintText(node)
        val desc = node.contentDescription?.toString().orEmpty()
        return PASSWORD_KEYWORDS.any { kw ->
            hint.contains(kw, ignoreCase = true) || desc.contains(kw, ignoreCase = true)
        }
    }

    private fun getEffectiveText(node: AccessibilityNodeInfo): String {
        val raw = node.text?.toString().orEmpty()
        if (raw.isEmpty()) return ""
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && node.isShowingHintText) {
            return ""
        }
        val hint = getHintText(node)
        if (hint.isNotEmpty() && raw == hint) {
            return ""
        }
        return raw
    }

    private fun getHintText(node: AccessibilityNodeInfo): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            node.hintText?.toString().orEmpty()
        } else {
            ""
        }
    }

    private fun isAllMaskChars(text: String): Boolean {
        if (text.isEmpty()) return false
        return text.all { ch -> ch == '\u2022' || ch == '*' || ch == '\u25CF' }
    }

    private fun forceSetNodeText(
        node: AccessibilityNodeInfo,
        value: String,
        clearFirst: Boolean
    ): Boolean {
        if (clearFirst) {
            performSetText(node, "")
        }

        if (performSetText(node, value)) {
            return true
        }

        // Fallback: focus, select existing content, then replace.
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val len = node.text?.length ?: 0
        if (len > 0) {
            val selArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, 0)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, len)
            }
            node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, selArgs)
        }
        return performSetText(node, value)
    }

    private fun performSetText(node: AccessibilityNodeInfo, value: String): Boolean {
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun recycleNodes(nodes: List<AccessibilityNodeInfo>) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
        for (node in nodes) {
            recycleSafely(node)
        }
    }

    @Suppress("DEPRECATION")
    private fun recycleSafely(node: AccessibilityNodeInfo) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            try {
                node.recycle()
            } catch (_: IllegalStateException) {
                // Node may already have been recycled.
            }
        }
    }
}
