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
    private const val KEY_AUTOFILL_USERNAME = "autofill_username"
    private const val KEY_AUTOFILL_PASSWORD = "autofill_password"
    private const val LEGACY_KEY_USERNAME = "enc_username"
    private const val LEGACY_KEY_PASSWORD = "enc_password"

    fun saveCredentials(context: Context, username: String, password: String) {
        val editor = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(LEGACY_KEY_USERNAME)
            .remove(LEGACY_KEY_PASSWORD)

        val trimmedUser = username.trim()
        if (trimmedUser.isNotEmpty()) {
            editor.putString(KEY_USERNAME, trimmedUser)
        }
        if (password.isNotEmpty()) {
            editor.putString(KEY_PASSWORD, password)
        }
        editor.apply()
    }

    fun getSavedUsername(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_USERNAME, null)?.takeIf { it.isNotEmpty() }
    }

    fun getSavedPassword(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getString(KEY_PASSWORD, null)?.takeIf { it.isNotEmpty() }
    }

    fun isUsernameAutofillEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTOFILL_USERNAME, true)
    }

    fun setUsernameAutofillEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTOFILL_USERNAME, enabled)
            .apply()
    }

    fun isPasswordAutofillEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(KEY_AUTOFILL_PASSWORD, true)
    }

    fun setPasswordAutofillEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_AUTOFILL_PASSWORD, enabled)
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
        // Excludes "पासवर्ड रीसेट" / "reset password" because that button appears on the login screen itself.
        private val RESET_OR_OTP_KEYWORDS = listOf(
            "new password", "confirm password", "enter otp", "verify otp",
            "नया पासवर्ड", "कन्फर्म पासवर्ड", "ओटीपी दर्ज", "ओटीपी सत्यापित"
        )
        private const val MAX_NON_LOGIN_LABEL_LENGTH = 36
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

            // Extra guard: skip when logged in (Logout/Sign Out) or on a reset/OTP screen.
            if (hasNonLoginIndicator(rootNode, rootNode)) {
                resetScreenState()
                return
            }

            val fillUsername = CredentialStore.isUsernameAutofillEnabled(context)
            val fillPassword = CredentialStore.isPasswordAutofillEnabled(context)
            if (!fillUsername && !fillPassword) {
                resetScreenState()
                return
            }

            val savedUsername = if (fillUsername) CredentialStore.getSavedUsername(context) else null
            val savedPassword = if (fillPassword) CredentialStore.getSavedPassword(context) else null
            if (savedUsername == null && savedPassword == null) {
                resetScreenState()
                return
            }

            if (savedUsername != null) {
                enforceUsername(usernameNode, savedUsername, now)
            } else {
                lastUsernameWriteTime = 0L
            }

            if (savedPassword != null) {
                enforcePassword(passwordNode, savedPassword, now)
            } else {
                lastEnforcedPassword = null
                consecutiveEmptyAfterPasswordWrite = 0
                lastPasswordWriteTime = 0L
            }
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

    private fun hasNonLoginIndicator(
        node: AccessibilityNodeInfo?,
        rootNode: AccessibilityNodeInfo
    ): Boolean {
        if (node == null) return false

        if (node.isVisibleToUser) {
            val text = node.text?.toString()?.trim().orEmpty()
            val desc = node.contentDescription?.toString()?.trim().orEmpty()
            val hint = getHintText(node).trim()
            if (matchesNonLoginLabel(text) || matchesNonLoginLabel(desc) || matchesNonLoginLabel(hint)) {
                if (node !== rootNode) recycleSafely(node)
                return true
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (hasNonLoginIndicator(node.getChild(i), rootNode)) {
                if (node !== rootNode) recycleSafely(node)
                return true
            }
        }

        if (node !== rootNode) recycleSafely(node)
        return false
    }

    private fun matchesNonLoginLabel(value: String): Boolean {
        if (value.isEmpty() || value.length > MAX_NON_LOGIN_LABEL_LENGTH) return false
        return LOGOUT_KEYWORDS.any { kw -> value.contains(kw, ignoreCase = true) } ||
            RESET_OR_OTP_KEYWORDS.any { kw -> value.contains(kw, ignoreCase = true) }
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
