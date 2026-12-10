package com.example.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import com.example.diagnostics.PipelineLogger
import org.json.JSONArray
import org.json.JSONObject

sealed interface DeviceActionOutcome {
    data class Success(val action: String, val message: String, val jsonPayload: String) : DeviceActionOutcome
    data class NeedsContactDisambiguation(
        val query: String,
        val matches: List<ContactMatch>,
        val jsonPayload: String,
    ) : DeviceActionOutcome
    data class NeedsPermission(
        val action: String,
        val permission: String,
        val pendingContactQuery: String? = null,
        val jsonPayload: String,
    ) : DeviceActionOutcome
    data class Failure(val action: String, val error: String, val jsonPayload: String) : DeviceActionOutcome
}

class DeviceActionBridge(
    private val context: Context,
    private val contactService: ContactService = ContactService(context),
) {
    companion object {
        private const val TAG = "DeviceActionBridge"

        private val ALLOWED_APPS: Map<String, List<String>> = mapOf(
            "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
            "youtube" to listOf("com.google.android.youtube"),
            "instagram" to listOf("com.instagram.android"),
            "maps" to listOf("com.google.android.apps.maps"),
            "google maps" to listOf("com.google.android.apps.maps"),
            "spotify" to listOf("com.spotify.music"),
            "chrome" to listOf("com.android.chrome"),
            "gmail" to listOf("com.google.android.gm"),
        )
    }

    fun openWhatsApp(): DeviceActionOutcome {
        return openAllowlistedPackages(
            action = "openWhatsApp",
            displayName = "WhatsApp",
            packages = ALLOWED_APPS.getValue("whatsapp"),
            fallbackWebUrl = null,
        )
    }

    fun openApp(appName: String): DeviceActionOutcome {
        val normalized = appName.trim().lowercase()
        if (normalized.isEmpty()) {
            return failure("openApp", "Please specify an app name.")
        }

        when (normalized) {
            "settings" -> {
                return launchIntent(
                    action = "openApp",
                    successMessage = "Opened Settings.",
                    intent = Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    notFoundMessage = "Could not open Settings on this device.",
                )
            }
            "camera" -> {
                return launchIntent(
                    action = "openApp",
                    successMessage = "Opened Camera.",
                    intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    notFoundMessage = "No camera app is available on this device.",
                )
            }
            "phone", "dialer" -> {
                return launchIntent(
                    action = "openApp",
                    successMessage = "Opened Phone dialer.",
                    intent = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    notFoundMessage = "No phone dialer is available on this device.",
                )
            }
        }

        val packages = ALLOWED_APPS[normalized]
            ?: return failure(
                "openApp",
                "'$appName' is not in the supported safe app allowlist (WhatsApp, YouTube, Instagram, Maps, Spotify, Chrome, Gmail, Camera, Settings, Phone).",
            )

        return openAllowlistedPackages(
            action = "openApp",
            displayName = appName.trim(),
            packages = packages,
            fallbackWebUrl = null,
        )
    }

    fun openUrl(rawUrl: String): DeviceActionOutcome {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) {
            return failure("openUrl", "URL cannot be empty.")
        }
        val candidate = if (!trimmed.contains("://")) "https://$trimmed" else trimmed
        val uri = runCatching { Uri.parse(candidate) }.getOrNull()
            ?: return failure("openUrl", "Invalid URL format.")

        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https" && scheme != "http") {
            PipelineLogger.warn(TAG, "Blocked unsafe URL scheme: $scheme")
            return failure("openUrl", "Only http and https URLs are permitted.")
        }
        val host = uri.host.orEmpty()
        if (host.isBlank() || !host.contains('.')) {
            return failure("openUrl", "Invalid website domain in URL.")
        }

        val intent = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launchIntent(
            action = "openUrl",
            successMessage = "Opened $candidate in browser.",
            intent = intent,
            notFoundMessage = "No browser is available to open $candidate.",
        )
    }

    fun makeCall(phoneNumber: String): DeviceActionOutcome {
        val trimmed = phoneNumber.trim()
        val sanitized = trimmed.replace(Regex("[^+\\d]"), "")
        val digitCount = sanitized.count { it.isDigit() }
        if (digitCount < 3 || digitCount > 16) {
            return failure("makeCall", "Invalid phone number '$phoneNumber'.")
        }

        val telUri = Uri.parse("tel:$sanitized")
        val dialIntent = Intent(Intent.ACTION_DIAL, telUri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return launchIntent(
            action = "makeCall",
            successMessage = "Opened phone dialer for $trimmed.",
            intent = dialIntent,
            notFoundMessage = "No phone dialer app is available on this device.",
        )
    }

    fun callContact(contactName: String): DeviceActionOutcome {
        return when (val lookup = contactService.findContactsByName(contactName)) {
            is ContactLookupResult.PermissionRequired -> {
                val payload = JSONObject().apply {
                    put("success", false)
                    put("action", "callContact")
                    put("error", "Contacts permission is required to search for '$contactName'.")
                }.toString()
                DeviceActionOutcome.NeedsPermission(
                    action = "callContact",
                    permission = android.Manifest.permission.READ_CONTACTS,
                    pendingContactQuery = contactName,
                    jsonPayload = payload,
                )
            }
            is ContactLookupResult.NotFound -> {
                failure("callContact", "No contact named '${lookup.query}' was found.")
            }
            is ContactLookupResult.Failure -> {
                failure("callContact", lookup.message)
            }
            is ContactLookupResult.SingleMatch -> {
                val contact = lookup.contact
                val dialResult = makeCall(contact.phoneNumber)
                if (dialResult is DeviceActionOutcome.Success) {
                    val payload = JSONObject().apply {
                        put("success", true)
                        put("action", "callContact")
                        put("contactName", contact.displayName)
                        put("phoneNumber", contact.phoneNumber)
                    }.toString()
                    DeviceActionOutcome.Success(
                        action = "callContact",
                        message = "Opened dialer for ${contact.displayName} (${contact.phoneNumber}).",
                        jsonPayload = payload,
                    )
                } else {
                    dialResult
                }
            }
            is ContactLookupResult.MultipleMatches -> {
                val contactsJson = JSONArray()
                lookup.matches.forEach { m ->
                    contactsJson.put(
                        JSONObject().apply {
                            put("name", m.displayName)
                            put("phoneNumber", m.phoneNumber)
                        },
                    )
                }
                val payload = JSONObject().apply {
                    put("success", false)
                    put("action", "callContact")
                    put("error", "Multiple matching contacts found")
                    put("contacts", contactsJson)
                }.toString()
                DeviceActionOutcome.NeedsContactDisambiguation(
                    query = lookup.query,
                    matches = lookup.matches,
                    jsonPayload = payload,
                )
            }
        }
    }

    private fun openAllowlistedPackages(
        action: String,
        displayName: String,
        packages: List<String>,
        fallbackWebUrl: String?,
    ): DeviceActionOutcome {
        val pm: PackageManager = context.packageManager
        for (pkg in packages) {
            val launchIntent = pm.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                return launchIntent(
                    action = action,
                    successMessage = "Opened $displayName.",
                    intent = launchIntent,
                    notFoundMessage = "$displayName could not be launched.",
                )
            }
        }

        if (fallbackWebUrl != null) {
            return openUrl(fallbackWebUrl)
        }

        PipelineLogger.warn(TAG, "$displayName is not installed on this device")
        return failure(action, "$displayName is not installed on this device.")
    }

    private fun launchIntent(
        action: String,
        successMessage: String,
        intent: Intent,
        notFoundMessage: String,
    ): DeviceActionOutcome {
        return try {
            context.startActivity(intent)
            PipelineLogger.info(TAG, "$action executed: $successMessage")
            val payload = JSONObject().apply {
                put("success", true)
                put("action", action)
                put("message", successMessage)
            }.toString()
            DeviceActionOutcome.Success(action, successMessage, payload)
        } catch (e: ActivityNotFoundException) {
            PipelineLogger.error(TAG, "$action failed: $notFoundMessage", e)
            failure(action, notFoundMessage)
        } catch (e: SecurityException) {
            PipelineLogger.error(TAG, "$action security restriction", e)
            failure(action, "Action blocked by Android security policy.")
        } catch (e: Exception) {
            PipelineLogger.error(TAG, "$action unexpected error", e)
            failure(action, e.localizedMessage ?: notFoundMessage)
        }
    }

    private fun failure(action: String, error: String): DeviceActionOutcome.Failure {
        val payload = JSONObject().apply {
            put("success", false)
            put("action", action)
            put("error", error)
        }.toString()
        return DeviceActionOutcome.Failure(action, error, payload)
    }
}
