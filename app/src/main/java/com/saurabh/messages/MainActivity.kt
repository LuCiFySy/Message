package com.saurabh.messages

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.text.Editable
import android.text.TextWatcher
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import android.provider.ContactsContract
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.content.Context
import android.widget.PopupWindow
import android.view.ViewGroup
import android.graphics.drawable.GradientDrawable
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        private const val SMS_PERMISSION_REQUEST = 100
        private const val CONTACTS_PERMISSION_REQUEST = 101
        private const val NOTIFICATION_PERMISSION_REQUEST = 102
    }

    private lateinit var conversationList: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var searchInput: EditText

    private var selectionMode = false
    private lateinit var selectionBackCallback: OnBackPressedCallback
    private var pendingSharedText: String? = null
    private var sharePickerOpen = false
    private var smsRoleRequestInProgress = false
    private var smsSetupDialogShowing = false
    private val selectedThreadIds = LinkedHashSet<String>()

    private val contactNameCache = HashMap<String, String?>()
    private var hasAnimatedConversationList = false

    private val smsRoleLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            smsRoleRequestInProgress = false

            if (isDefaultSmsApp()) {
                checkSmsAccess()
            } else {
                showSmsRoleDeniedDialog()
            }
        }

    private val contactPickerLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            sharePickerOpen = false

            if (result.resultCode != RESULT_OK) {
                pendingSharedText = null
                return@registerForActivityResult
            }

            val contactUri = result.data?.data
            if (contactUri == null) {
                pendingSharedText = null
                return@registerForActivityResult
            }

            contentResolver.query(
                contactUri,
                arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val numberIndex = cursor.getColumnIndex(
                        ContactsContract.CommonDataKinds.Phone.NUMBER
                    )

                    if (numberIndex >= 0) {
                        val address = cursor.getString(numberIndex)?.trim()

                        if (!address.isNullOrBlank()) {
                            val threadId =
                                Telephony.Threads.getOrCreateThreadId(this, address)

                            val sharedText = pendingSharedText
                            pendingSharedText = null

                            val intent = Intent(
                                this,
                                ConversationActivity::class.java
                            ).apply {
                                putExtra("thread_id", threadId.toString())
                                putExtra("address", address)

                                if (!sharedText.isNullOrBlank()) {
                                    putExtra("shared_text", sharedText)
                                }
                            }

                            startActivity(intent)
                        }
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        selectionBackCallback = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                exitSelectionMode()
            }
        }
        onBackPressedDispatcher.addCallback(this, selectionBackCallback)

        if (intent.action == Intent.ACTION_SEND) {
            pendingSharedText =
                intent.getStringExtra(Intent.EXTRA_TEXT)
        }

        val mainRoot = findViewById<View>(R.id.mainRoot)

        ViewCompat.setOnApplyWindowInsetsListener(mainRoot) { view, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(view.paddingLeft, systemBars.top, view.paddingRight, systemBars.bottom)
            insets
        }

        ViewCompat.requestApplyInsets(mainRoot)

        conversationList = findViewById(R.id.conversationList)
        emptyText = findViewById(R.id.emptyText)

        searchInput = findViewById(R.id.searchInput)

        findViewById<View>(R.id.moreButton).setOnClickListener {
            startActivity(
                Intent(this, SettingsActivity::class.java)
            )
            overridePendingTransition(R.anim.messages_activity_enter, R.anim.messages_activity_exit)
        }

        findViewById<View>(R.id.searchButton).setOnClickListener {
            openSearch()
        }

        findViewById<View>(R.id.searchBack).setOnClickListener {
            closeSearch()
        }

        findViewById<TextView>(R.id.startChatButton).setOnClickListener {
            val input = EditText(this).apply {
                hint = "Phone number"
                inputType = android.text.InputType.TYPE_CLASS_PHONE
                setSingleLine(true)
                textSize = 17f
                setPadding(0, 0, 0, 0)
            }

            val chooseContact = TextView(this).apply {
                text = "Choose contact"
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_primary
                    )
                )
                setPadding(dp(12), dp(8), dp(12), dp(8))
                isClickable = true
                isFocusable = true
            }

            val title = TextView(this).apply {
                text = "Start chat"
                textSize = 22f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_text_primary
                    )
                )
            }

            val cancel = TextView(this).apply {
                text = "Cancel"
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_primary
                    )
                )
                setPadding(dp(16), 0, dp(16), 0)
                minHeight = dp(48)
                isClickable = true
                isFocusable = true
            }

            val message = TextView(this).apply {
                text = "Message"
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_primary
                    )
                )
                setPadding(dp(16), 0, dp(16), 0)
                minHeight = dp(48)
                isClickable = true
                isFocusable = true
            }

            val buttons = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            }

            buttons.addView(
                chooseContact,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(48)
                )
            )

            buttons.addView(
                cancel,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(48)
                )
            )

            buttons.addView(
                message,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    dp(48)
                )
            )

            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(18), dp(18), dp(10), dp(6))

                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(
                        ContextCompat.getColor(
                            this@MainActivity,
                            R.color.messages_surface
                        )
                    )
                    cornerRadius = dp(24).toFloat()
                }
            }

            container.addView(title)

            container.addView(
                input,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(48)
                ).apply {
                    topMargin = dp(14)
                }
            )

                        container.addView(
                buttons,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(48)
                ).apply {
                    topMargin = dp(4)
                }
            )

            val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
                .setView(container)
                .create()

            cancel.setOnClickListener {
                dialog.dismiss()
            }

            message.setOnClickListener {
                val address = input.text.toString().trim()

                if (address.isBlank()) {
                    input.error = "Enter a phone number"
                    return@setOnClickListener
                }

                val threadId =
                    Telephony.Threads.getOrCreateThreadId(this, address)

                dialog.dismiss()

                startActivity(
                    Intent(this, ConversationActivity::class.java).apply {
                        putExtra("thread_id", threadId.toString())
                        putExtra("address", address)
                    }
                )
            }

            chooseContact.setOnClickListener {
                dialog.dismiss()

                contactPickerLauncher.launch(
                    Intent(
                        Intent.ACTION_PICK,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                    )
                )
            }

            // Configure the dialog window before it is shown so Android
            // performs its first layout at the final size, avoiding a second
            // resize/reposition immediately after the entrance animation.
            dialog.window?.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(
                    android.graphics.Color.TRANSPARENT
                )
            )
            dialog.window?.setLayout(
                dp(330),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )

            dialog.show()
        }

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(
                s: CharSequence?,
                start: Int,
                count: Int,
                after: Int
            ) {
            }

            override fun onTextChanged(
                s: CharSequence?,
                start: Int,
                before: Int,
                count: Int
            ) {
                loadConversations(s?.toString()?.trim() ?: "")
            }

            override fun afterTextChanged(s: Editable?) {
            }
        })

        findViewById<TextView>(R.id.unreadChip).setOnClickListener {
            showUnreadOnly = !showUnreadOnly

            findViewById<TextView>(R.id.unreadChip).setBackgroundResource(
                if (showUnreadOnly) R.drawable.bg_chip_selected
                else R.drawable.bg_chip
            )

            findViewById<TextView>(R.id.unreadChip).setTextColor(
                ContextCompat.getColor(
                    this,
                    if (showUnreadOnly) R.color.messages_chip_selected_text
                    else R.color.messages_text_secondary
                )
            )

            loadConversations(searchInput.text.toString().trim())
        }

        findViewById<TextView>(R.id.archivedChip).setOnClickListener {
            showArchivedOnly = !showArchivedOnly

            findViewById<TextView>(R.id.archivedChip).setBackgroundResource(
                if (showArchivedOnly) R.drawable.bg_chip_selected
                else R.drawable.bg_chip
            )

            findViewById<TextView>(R.id.archivedChip).setTextColor(
                ContextCompat.getColor(
                    this,
                    if (showArchivedOnly) R.color.messages_chip_selected_text
                    else R.color.messages_text_secondary
                )
            )

            if (showArchivedOnly) {
                showUnreadOnly = false

                findViewById<TextView>(R.id.unreadChip).setBackgroundResource(
                    R.drawable.bg_chip
                )

                findViewById<TextView>(R.id.unreadChip).setTextColor(
                    ContextCompat.getColor(
                        this,
                        R.color.messages_text_secondary
                    )
                )
            }

            loadConversations(searchInput.text.toString().trim())
        }

        checkSmsAccess()
    }

    private var firstResume = true
    private var showUnreadOnly = false
    private var showArchivedOnly = false

    private val archivedThreads: MutableSet<String>
        get() = getSharedPreferences("messages_settings", MODE_PRIVATE)
            .getStringSet("archived_threads", emptySet())
            ?.toMutableSet()
            ?: mutableSetOf()


    override fun onResume() {
        super.onResume()

        if (pendingSharedText != null && !sharePickerOpen) {
            sharePickerOpen = true

            contactPickerLauncher.launch(
                Intent(
                    Intent.ACTION_PICK,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                )
            )
            return
        }

        if (firstResume) {
            firstResume = false
            return
        }

        if (::conversationList.isInitialized &&
            !smsRoleRequestInProgress &&
            !smsSetupDialogShowing
        ) {
            if (isDefaultSmsApp()) {
                checkSmsAccess()
            } else {
                showSmsSetupDialog()
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)

        if (intent?.action == Intent.ACTION_SEND) {
            pendingSharedText =
                intent.getStringExtra(Intent.EXTRA_TEXT)

            if (!pendingSharedText.isNullOrBlank() && !sharePickerOpen) {
                sharePickerOpen = true

                contactPickerLauncher.launch(
                    Intent(
                        Intent.ACTION_PICK,
                        ContactsContract.CommonDataKinds.Phone.CONTENT_URI
                    )
                )
            }
        }
    }

    private fun openSearch() {
        findViewById<View>(R.id.mainTopBar).visibility = View.GONE
        findViewById<View>(R.id.greetingText).visibility = View.GONE
        findViewById<View>(R.id.searchContainer).visibility = View.VISIBLE
        findViewById<View>(R.id.filterContainer).visibility = View.GONE

        searchInput.requestFocus()

        val inputMethodManager =
            getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

        inputMethodManager.showSoftInput(
            searchInput,
            InputMethodManager.SHOW_IMPLICIT
        )
    }

    private fun closeSearch() {
        searchInput.text.clear()

        val inputMethodManager =
            getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager

        inputMethodManager.hideSoftInputFromWindow(
            searchInput.windowToken,
            0
        )

        findViewById<View>(R.id.searchContainer).visibility = View.GONE
        findViewById<View>(R.id.mainTopBar).visibility = View.VISIBLE
        findViewById<View>(R.id.greetingText).visibility = View.VISIBLE
        findViewById<View>(R.id.filterContainer).visibility = View.VISIBLE

        loadConversations()
    }

    private fun checkSmsAccess() {
        if (isDefaultSmsApp()) {
            if (hasSmsPermission()) {
                if (hasContactsPermission()) {
                    if (hasNotificationPermission()) {
                        loadConversations()
                    } else {
                        requestNotificationPermission()
                    }
                } else {
                    requestContactsPermission()
                }
            } else {
                requestSmsPermission()
            }
        } else {
            conversationList.removeAllViews()
            emptyText.visibility = View.VISIBLE
            emptyText.text = "Set Messages as the default SMS app to continue"
            showSmsSetupDialog()
        }
    }

    private fun isDefaultSmsApp(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val roleManager = getSystemService(RoleManager::class.java)
            roleManager?.isRoleHeld(RoleManager.ROLE_SMS) == true
        } else {
            Telephony.Sms.getDefaultSmsPackage(this) == packageName
        }
    }

    private fun requestDefaultSmsApp() {
        if (smsRoleRequestInProgress || isDefaultSmsApp()) {
            return
        }

        smsRoleRequestInProgress = true

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val roleManager = getSystemService(RoleManager::class.java)

                if (
                    roleManager != null &&
                    roleManager.isRoleAvailable(RoleManager.ROLE_SMS)
                ) {
                    val intent = roleManager.createRequestRoleIntent(
                        RoleManager.ROLE_SMS
                    )
                    smsRoleLauncher.launch(intent)
                } else {
                    smsRoleRequestInProgress = false
                    showSmsRoleDeniedDialog()
                }
            } else {
                @Suppress("DEPRECATION")
                val intent =
                    Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT).apply {
                        putExtra(
                            Telephony.Sms.Intents.EXTRA_PACKAGE_NAME,
                            packageName
                        )
                    }

                smsRoleLauncher.launch(intent)
            }
        } catch (_: Exception) {
            smsRoleRequestInProgress = false
            showSmsRoleDeniedDialog()
        }
    }

    private fun showSmsSetupDialog() {
        if (smsSetupDialogShowing || isDefaultSmsApp()) {
            return
        }

        smsSetupDialogShowing = true

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Set up Messages")
            .setMessage(
                "Messages needs to be your default SMS app to read and send messages.\n\n" +
                "If Android says access is restricted, open App info, tap the three-dot menu, " +
                "choose Allow restricted settings, return here, and tap Set as default again."
            )
            .setNegativeButton("Close") { dialog, _ ->
                smsSetupDialogShowing = false
                dialog.dismiss()
            }
            .setNeutralButton("Open App Info") { dialog, _ ->
                smsSetupDialogShowing = false
                dialog.dismiss()

                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            .setPositiveButton("Set as default") { dialog, _ ->
                smsSetupDialogShowing = false
                dialog.dismiss()
                requestDefaultSmsApp()
            }
            .setOnDismissListener {
                smsSetupDialogShowing = false
            }
            .show()
    }

    private fun showSmsRoleDeniedDialog() {
        if (smsSetupDialogShowing || isDefaultSmsApp()) {
            return
        }

        smsSetupDialogShowing = true

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle("Default SMS access was not granted")
            .setMessage(
                "Android did not allow Messages to become the default SMS app.\n\n" +
                "If access is restricted, open App info, tap the three-dot menu, " +
                "choose Allow restricted settings, return here, and try again."
            )
            .setNegativeButton("Close") { dialog, _ ->
                smsSetupDialogShowing = false
                dialog.dismiss()
            }
            .setNeutralButton("Open App Info") { dialog, _ ->
                smsSetupDialogShowing = false
                dialog.dismiss()

                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
            }
            .setPositiveButton("Try again") { dialog, _ ->
                smsSetupDialogShowing = false
                dialog.dismiss()
                requestDefaultSmsApp()
            }
            .setOnDismissListener {
                smsSetupDialogShowing = false
            }
            .show()
    }

    private fun hasSmsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true
        }

        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                NOTIFICATION_PERMISSION_REQUEST
            )
        }
    }

    private fun requestSmsPermission() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(
                Manifest.permission.READ_SMS,
                Manifest.permission.READ_CONTACTS
            ),
            SMS_PERMISSION_REQUEST
        )
    }

    private fun requestContactsPermission() {
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.READ_CONTACTS),
            CONTACTS_PERMISSION_REQUEST
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(
            requestCode,
            permissions,
            grantResults
        )

        if (requestCode == SMS_PERMISSION_REQUEST) {
            var smsGranted = false

            for (i in permissions.indices) {
                if (permissions[i] == Manifest.permission.READ_SMS &&
                    grantResults.getOrNull(i) == PackageManager.PERMISSION_GRANTED
                ) {
                    smsGranted = true
                    break
                }
            }

            if (smsGranted) {
                loadConversations()
            } else {
                conversationList.removeAllViews()
                emptyText.visibility = View.VISIBLE
                emptyText.text = "SMS permission is required to show messages"
            }
        }

        if (requestCode == CONTACTS_PERMISSION_REQUEST) {
            if (hasSmsPermission()) {
                if (hasNotificationPermission()) {
                    loadConversations()
                } else {
                    requestNotificationPermission()
                }
            }
        }

        if (requestCode == NOTIFICATION_PERMISSION_REQUEST) {
            if (hasSmsPermission() && hasContactsPermission()) {
                loadConversations()
            }
        }
    }

    private data class Conversation(
        val threadId: String,
        val address: String,
        val displayName: String,
        val body: String,
        val date: Long,
        val unreadCount: Int
    )

    private fun getContactName(phoneNumber: String): String? {
        if (!hasContactsPermission()) return null

        return try {
            val lookupUri = ContactsContract.PhoneLookup.CONTENT_FILTER_URI
                .buildUpon()
                .appendPath(phoneNumber)
                .build()

            contentResolver.query(
                lookupUri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(
                        cursor.getColumnIndexOrThrow(
                            ContactsContract.PhoneLookup.DISPLAY_NAME
                        )
                    )
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun loadConversations(searchQuery: String = "") {
        val queryText = searchQuery.trim()

        Thread {
            val conversations = LinkedHashMap<String, Conversation>()

            val projection = arrayOf(
                Telephony.Sms.THREAD_ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.READ
            )

            try {
                contentResolver.query(
                    Uri.parse("content://sms"),
                    projection,
                    null,
                    null,
                    "${Telephony.Sms.DATE} DESC"
                )?.use { cursor ->

                    val threadIdIndex =
                        cursor.getColumnIndex(Telephony.Sms.THREAD_ID)
                    val addressIndex =
                        cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                    val bodyIndex =
                        cursor.getColumnIndex(Telephony.Sms.BODY)
                    val dateIndex =
                        cursor.getColumnIndex(Telephony.Sms.DATE)
                    val readIndex =
                        cursor.getColumnIndex(Telephony.Sms.READ)

                    while (cursor.moveToNext()) {
                        val threadId =
                            cursor.getString(threadIdIndex) ?: continue
                        val address =
                            cursor.getString(addressIndex) ?: "Unknown"

                        if (BlockHelper.isBlocked(this@MainActivity, address)) {
                            continue
                        }

                        val body =
                            cursor.getString(bodyIndex) ?: ""
                        val date =
                            cursor.getLong(dateIndex)
                        val read =
                            cursor.getInt(readIndex)

                        val displayName = if (contactNameCache.containsKey(address)) {
                            contactNameCache[address] ?: address
                        } else {
                            val name = getContactName(address)
                            contactNameCache[address] = name
                            name ?: address
                        }

                        if (queryText.isNotEmpty()) {
                            val query = queryText.lowercase(Locale.getDefault())

                            if (!address.lowercase(Locale.getDefault()).contains(query) &&
                                !displayName.lowercase(Locale.getDefault()).contains(query) &&
                                !body.lowercase(Locale.getDefault()).contains(query)
                            ) {
                                continue
                            }
                        }

                        val existing = conversations[threadId]

                        if (existing == null) {
                            conversations[threadId] = Conversation(
                                threadId = threadId,
                                address = address,
                                displayName = displayName,
                                body = body,
                                date = date,
                                unreadCount = if (read == 0) 1 else 0
                            )
                        } else if (read == 0) {
                            conversations[threadId] = existing.copy(
                                unreadCount = existing.unreadCount + 1
                            )
                        }
                    }
                }

                // Include MMS-only conversations as well. MMS dates are stored in seconds,
                // while SMS dates are stored in milliseconds.
                contentResolver.query(
                    Telephony.Mms.CONTENT_URI,
                    arrayOf(Telephony.Mms._ID, Telephony.Mms.THREAD_ID, Telephony.Mms.DATE, Telephony.Mms.READ, Telephony.Mms.MESSAGE_BOX),
                    null,
                    null,
                    "${Telephony.Mms.DATE} DESC"
                )?.use { mmsCursor ->
                    val idIndex = mmsCursor.getColumnIndexOrThrow(Telephony.Mms._ID)
                    val threadIndex = mmsCursor.getColumnIndexOrThrow(Telephony.Mms.THREAD_ID)
                    val dateIndex = mmsCursor.getColumnIndexOrThrow(Telephony.Mms.DATE)
                    val readIndex = mmsCursor.getColumnIndexOrThrow(Telephony.Mms.READ)
                    val boxIndex = mmsCursor.getColumnIndexOrThrow(Telephony.Mms.MESSAGE_BOX)
                    while (mmsCursor.moveToNext()) {
                        val mmsId = mmsCursor.getLong(idIndex)
                        val threadId = mmsCursor.getString(threadIndex) ?: continue
                        val date = mmsCursor.getLong(dateIndex) * 1000L
                        val read = mmsCursor.getInt(readIndex)
                        val box = mmsCursor.getInt(boxIndex)
                        val addressUri = Uri.parse("content://mms/$mmsId/addr")
                        var address: String? = null
                        contentResolver.query(addressUri, arrayOf(Telephony.Mms.Addr.ADDRESS, Telephony.Mms.Addr.TYPE), null, null, null)?.use { addrCursor ->
                            while (addrCursor.moveToNext()) {
                                val candidate = addrCursor.getString(0)
                                val type = addrCursor.getInt(1)
                                if (!candidate.isNullOrBlank() && candidate != "insert-address-token" &&
                                    ((box == Telephony.Mms.MESSAGE_BOX_INBOX && type == 137) ||
                                     (box != Telephony.Mms.MESSAGE_BOX_INBOX && type == 151))) {
                                    address = candidate
                                    break
                                }
                            }
                        }
                        if (address.isNullOrBlank()) continue
                        if (BlockHelper.isBlocked(this@MainActivity, address!!)) continue
                        var body = "MMS message"
                        contentResolver.query(Uri.parse("content://mms/$mmsId/part"), arrayOf(Telephony.Mms.Part.CONTENT_TYPE, Telephony.Mms.Part.TEXT), null, null, null)?.use { partCursor ->
                            while (partCursor.moveToNext()) {
                                val contentType = partCursor.getString(0).orEmpty()
                                val text = partCursor.getString(1)
                                if (contentType.startsWith("text/") && !text.isNullOrBlank()) { body = text; break }
                            }
                        }
                        val displayName = if (contactNameCache.containsKey(address!!)) {
                            contactNameCache[address!!] ?: address!!
                        } else {
                            val name = getContactName(address!!)
                            contactNameCache[address!!] = name
                            name ?: address!!
                        }
                        if (queryText.isNotEmpty()) {
                            val query = queryText.lowercase(Locale.getDefault())
                            if (!address!!.lowercase(Locale.getDefault()).contains(query) &&
                                !displayName.lowercase(Locale.getDefault()).contains(query) &&
                                !body.lowercase(Locale.getDefault()).contains(query)) continue
                        }
                        val existing = conversations[threadId]
                        if (existing == null) {
                            conversations[threadId] = Conversation(threadId, address!!, displayName, body, date, if (read == 0) 1 else 0)
                        } else {
                            conversations[threadId] = existing.copy(
                                address = if (date > existing.date) address!! else existing.address,
                                displayName = if (date > existing.date) displayName else existing.displayName,
                                body = if (date > existing.date) body else existing.body,
                                date = maxOf(existing.date, date),
                                unreadCount = existing.unreadCount + if (read == 0) 1 else 0
                            )
                        }
                    }
                }

                val archived = archivedThreads

                val archiveIterator = conversations.entries.iterator()
                while (archiveIterator.hasNext()) {
                    val entry = archiveIterator.next()
                    val isArchived = archived.contains(entry.key)

                    if (showArchivedOnly != isArchived) {
                        archiveIterator.remove()
                    }
                }

                if (showUnreadOnly) {
                    val iterator = conversations.entries.iterator()
                    while (iterator.hasNext()) {
                        if (iterator.next().value.unreadCount == 0) {
                            iterator.remove()
                        }
                    }
                }

                runOnUiThread {
                    conversationList.removeAllViews()

                    if (conversations.isEmpty()) {
                        emptyText.visibility = View.VISIBLE
                        emptyText.text =
                            if (queryText.isEmpty()) {
                                "No conversations yet"
                            } else {
                                "No matching conversations"
                            }
                    } else {
                        emptyText.visibility = View.GONE

                        val shouldAnimateRows = !hasAnimatedConversationList
                        conversations.values.sortedByDescending { it.date }
                            .forEachIndexed { index, conversation ->
                                addConversationView(conversation, shouldAnimateRows, index)
                            }
                        hasAnimatedConversationList = true
                    }
                }

            } catch (e: SecurityException) {
                runOnUiThread {
                    conversationList.removeAllViews()
                    emptyText.visibility = View.VISIBLE
                    emptyText.text =
                        "SMS permission is required to show messages"
                }
            } catch (e: Exception) {
                runOnUiThread {
                    conversationList.removeAllViews()
                    emptyText.visibility = View.VISIBLE
                    emptyText.text = "Unable to load messages"
                }
            }
        }.start()
    }

    private fun conversationSelectionBackground(): GradientDrawable {
        return GradientDrawable().apply {
            cornerRadius = dp(20).toFloat()
            // Match the soft amber selection tint used by message bubbles.
            setColor(Color.argb(58, 255, 183, 77))
            setStroke(
                dp(2),
                Color.argb(175, 255, 205, 130)
            )
        }
    }

    private fun enterSelectionMode(threadId: String) {
        selectionMode = true
        selectionBackCallback.isEnabled = true
        selectedThreadIds.clear()
        selectedThreadIds.add(threadId)

        findViewById<View>(R.id.mainTopBar).visibility = View.GONE
        findViewById<View>(R.id.greetingText).visibility = View.GONE
        findViewById<View>(R.id.searchContainer).visibility = View.GONE
        findViewById<View>(R.id.filterContainer).visibility = View.GONE
        findViewById<View>(R.id.selectionToolbar).visibility = View.VISIBLE

        updateSelectionToolbar()
        loadConversations(searchInput.text.toString().trim())
    }

    private fun exitSelectionMode() {
        selectionMode = false
        selectionBackCallback.isEnabled = false
        selectedThreadIds.clear()

        findViewById<View>(R.id.selectionToolbar).visibility = View.GONE
        findViewById<View>(R.id.mainTopBar).visibility = View.VISIBLE
        findViewById<View>(R.id.greetingText).visibility = View.VISIBLE
        findViewById<View>(R.id.searchContainer).visibility = View.GONE
        findViewById<View>(R.id.filterContainer).visibility = View.VISIBLE

        loadConversations(searchInput.text.toString().trim())
    }

    private fun updateSelectionToolbar() {
        val count = selectedThreadIds.size

        findViewById<TextView>(R.id.selectionCount).text =
            "$count selected"

        findViewById<TextView>(R.id.selectionClose).setOnClickListener {
            exitSelectionMode()
        }

        findViewById<TextView>(R.id.selectionArchive).apply {
            text = if (showArchivedOnly) "Unarchive" else "Archive"

            setOnClickListener {
                archiveSelectedConversations()
            }
        }

        findViewById<TextView>(R.id.selectionDelete).setOnClickListener {
            deleteSelectedConversations()
        }
    }


    private fun showConversationMenu(
        anchor: View,
        conversation: Conversation
    ) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = GradientDrawable().apply {
                setColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_surface
                    )
                )
                cornerRadius = dp(20).toFloat()
            }
            elevation = dp(8).toFloat()
        }

        val popup = PopupWindow(
            container,
            dp(220),
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dp(8).toFloat()
            isOutsideTouchable = true
        }

        fun addAction(
            title: String,
            action: () -> Unit
        ) {
            val item = TextView(this).apply {
                text = title
                textSize = 15f
                gravity = Gravity.CENTER_VERTICAL
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_text_primary
                    )
                )
                setPadding(dp(16), 0, dp(16), 0)
                isClickable = true
                isFocusable = true
                minHeight = dp(52)

                setOnClickListener {
                    popup.dismiss()
                    action()
                }
            }

            container.addView(
                item,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(52)
                )
            )
        }

        addAction("Delete") {
            deleteConversation(conversation.threadId)
        }

        addAction("Select") {
            enterSelectionMode(conversation.threadId)
        }

        addAction(
            if (showArchivedOnly) "Unarchive" else "Archive"
        ) {
            toggleArchive(conversation.threadId)
        }

        addAction("Call") {
            val intent = Intent(
                Intent.ACTION_DIAL,
                Uri.parse("tel:${Uri.encode(conversation.address)}")
            )
            startActivity(intent)
        }

        popup.showAsDropDown(
            anchor,
            dp(12),
            -anchor.height + dp(8)
        )
    }

    private fun deleteConversation(threadId: String) {
        val dialogContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(16), dp(12))

            background = GradientDrawable().apply {
                setColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_surface
                    )
                )
                cornerRadius = dp(24).toFloat()
            }
        }

        val title = TextView(this).apply {
            text = "Delete conversation?"
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_text_primary
                )
            )
        }

        val message = TextView(this).apply {
            text = "All messages in this conversation will be deleted."
            textSize = 15f
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_text_secondary
                )
            )
            setPadding(0, dp(10), 0, dp(16))
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }

        val cancel = TextView(this).apply {
            text = "CANCEL"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_text_secondary
                )
            )
            setPadding(dp(16), 0, dp(16), 0)
            minHeight = dp(48)
            isClickable = true
        }

        val delete = TextView(this).apply {
            text = "DELETE"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_primary
                )
            )
            setPadding(dp(16), 0, dp(16), 0)
            minHeight = dp(48)
            isClickable = true
        }

        buttons.addView(cancel)
        buttons.addView(delete)

        dialogContainer.addView(title)
        dialogContainer.addView(message)
        dialogContainer.addView(
            buttons,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        )

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogContainer)
            .create()

        cancel.setOnClickListener {
            dialog.dismiss()
        }

        delete.setOnClickListener {
            dialog.dismiss()

            Thread {
                try {
                    NotificationHelper.cancelThreadNotifications(
                        this@MainActivity,
                        threadId.toLong()
                    )
                    contentResolver.delete(
                        Telephony.Sms.CONTENT_URI,
                        "${Telephony.Sms.THREAD_ID}=?",
                        arrayOf(threadId)
                    )
                } catch (_: Exception) {
                }

                runOnUiThread {
                    loadConversations(searchInput.text.toString().trim())
                }
            }.start()
        }

        dialog.window?.setBackgroundDrawable(
            ColorDrawable(Color.TRANSPARENT)
        )

        dialog.show()

        dialog.window?.setBackgroundDrawable(
            ColorDrawable(Color.TRANSPARENT)
        )

        dialog.window?.setLayout(
            dp(340),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun archiveSelectedConversations() {
        if (selectedThreadIds.isEmpty()) return

        val prefs = getSharedPreferences("messages_settings", MODE_PRIVATE)
        val archived = prefs.getStringSet(
            "archived_threads",
            emptySet()
        )?.toMutableSet() ?: mutableSetOf()

        if (showArchivedOnly) {
            archived.removeAll(selectedThreadIds)
        } else {
            archived.addAll(selectedThreadIds)
        }

        prefs.edit()
            .putStringSet("archived_threads", archived)
            .apply()

        exitSelectionMode()
    }

    private fun deleteSelectedConversations() {
        if (selectedThreadIds.isEmpty()) return

        val count = selectedThreadIds.size

        val dialogContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_surface
                    )
                )
                cornerRadius = dp(24).toFloat()
            }
        }

        val title = TextView(this).apply {
            text = "Delete $count conversations?"
            textSize = 22f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_text_primary
                )
            )
        }

        val message = TextView(this).apply {
            text = "All messages in the selected conversations will be deleted."
            textSize = 15f
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_text_secondary
                )
            )
            setPadding(0, dp(10), 0, dp(16))
        }

        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }

        val cancel = TextView(this).apply {
            text = "CANCEL"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_text_secondary
                )
            )
            setPadding(dp(16), 0, dp(16), 0)
            minHeight = dp(48)
        }

        val delete = TextView(this).apply {
            text = "DELETE"
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_primary
                )
            )
            setPadding(dp(16), 0, dp(16), 0)
            minHeight = dp(48)
        }

        buttons.addView(cancel)
        buttons.addView(delete)

        dialogContainer.addView(title)
        dialogContainer.addView(message)
        dialogContainer.addView(
            buttons,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(48)
            )
        )

        val dialog = androidx.appcompat.app.AlertDialog.Builder(this)
            .setView(dialogContainer)
            .create()

        cancel.setOnClickListener {
            dialog.dismiss()
        }

        delete.setOnClickListener {
            dialog.dismiss()

            val threads = selectedThreadIds.toList()

            Thread {
                threads.forEach { threadId ->
                    try {
                        NotificationHelper.cancelThreadNotifications(
                            this@MainActivity,
                            threadId.toLong()
                        )
                        contentResolver.delete(
                            Telephony.Sms.CONTENT_URI,
                            "${Telephony.Sms.THREAD_ID}=?",
                            arrayOf(threadId)
                        )
                    } catch (_: Exception) {
                    }
                }

                runOnUiThread {
                    exitSelectionMode()
                }
            }.start()
        }

        dialog.show()

        dialog.window?.setBackgroundDrawable(
            ColorDrawable(Color.TRANSPARENT)
        )

        dialog.window?.setLayout(
            dp(340),
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun toggleArchive(threadId: String) {
        val prefs = getSharedPreferences("messages_settings", MODE_PRIVATE)
        val archived = prefs.getStringSet(
            "archived_threads",
            emptySet()
        )?.toMutableSet() ?: mutableSetOf()

        val wasArchived = archived.contains(threadId)

        if (wasArchived) {
            archived.remove(threadId)
        } else {
            archived.add(threadId)
        }

        prefs.edit()
            .putStringSet("archived_threads", archived)
            .apply()

        loadConversations(searchInput.text.toString().trim())
    }

    private fun setupConversationSwipe(
        row: View,
        conversation: Conversation
    ) {
        val prefs = getSharedPreferences("messages_settings", MODE_PRIVATE)
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        val swipeDistance = dp(120)

        var downX = 0f
        var downY = 0f
        var swiping = false
        var cancelledClick = false

        row.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    swiping = false
                    cancelledClick = false

                    view.parent?.requestDisallowInterceptTouchEvent(false)

                    false
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY

                    if (!swiping &&
                        (kotlin.math.abs(dx) > touchSlop ||
                         kotlin.math.abs(dy) > touchSlop)
                    ) {
                        if (kotlin.math.abs(dx) > kotlin.math.abs(dy)) {
                            swiping = true
                            cancelledClick = true
                            view.parent?.requestDisallowInterceptTouchEvent(true)
                        } else {
                            view.parent?.requestDisallowInterceptTouchEvent(false)
                            return@setOnTouchListener false
                        }
                    }

                    if (swiping) {
                        val limitedDx = dx.coerceIn(
                            -view.width.toFloat(),
                            view.width.toFloat()
                        )
                        view.translationX = limitedDx
                        true
                    } else {
                        false
                    }
                }

                MotionEvent.ACTION_UP -> {
                    if (swiping) {
                        view.parent?.requestDisallowInterceptTouchEvent(true)

                        val dx = event.rawX - downX

                        view.animate()
                            .translationX(0f)
                            .setDuration(180)
                            .start()

                        if (kotlin.math.abs(dx) >= swipeDistance) {
                            val action = if (dx < 0) {
                                prefs.getString(
                                    SettingsActivity.PREF_SWIPE_LEFT,
                                    SettingsActivity.SWIPE_ACTION_ARCHIVE
                                ) ?: SettingsActivity.SWIPE_ACTION_ARCHIVE
                            } else {
                                prefs.getString(
                                    SettingsActivity.PREF_SWIPE_RIGHT,
                                    SettingsActivity.SWIPE_ACTION_DELETE
                                ) ?: SettingsActivity.SWIPE_ACTION_DELETE
                            }

                            if (action == SettingsActivity.SWIPE_ACTION_DELETE) {
                                deleteConversation(conversation.threadId)
                            } else {
                                toggleArchive(conversation.threadId)
                            }
                        }

                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        true
                    } else {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        false
                    }
                }

                MotionEvent.ACTION_CANCEL -> {
                    if (swiping) {
                        view.animate()
                            .translationX(0f)
                            .setDuration(180)
                            .start()
                    }

                    swiping = false
                    cancelledClick = false
                    view.parent?.requestDisallowInterceptTouchEvent(false)
                    false
                }

                else -> false
            }
        }
    }

    private fun addConversationView(
        conversation: Conversation,
        animateEntrance: Boolean = false,
        position: Int = 0
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(76)
            setPadding(
                dp(20),
                dp(10),
                dp(16),
                dp(10)
            )
            isClickable = true
            isFocusable = true
            background =
                if (selectionMode && selectedThreadIds.contains(conversation.threadId)) {
                    conversationSelectionBackground()
                } else {
                    null
                }
        }

        val avatarContainer =
            android.widget.FrameLayout(this)

        val avatar = TextView(this).apply {
            val initial = conversation.displayName
                .filter { it.isLetterOrDigit() }
                .firstOrNull()
                ?.uppercaseChar()
                ?.toString()
                ?: "?"

            text = initial
            textSize = 20f
            gravity = Gravity.CENTER

            setTextColor(
                Color.rgb(220, 231, 255)
            )

            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(136, 26, 63, 134))
                setStroke(
                    dp(1),
                    Color.rgb(63, 102, 199)
                )
            }
        }

        avatarContainer.addView(
            avatar,
            android.widget.FrameLayout.LayoutParams(
                dp(48),
                dp(48)
            )
        )

        row.addView(
            avatarContainer,
            LinearLayout.LayoutParams(
                dp(48),
                dp(48)
            ).apply {
                marginEnd = dp(14)
            }
        )

        loadContactPhoto(
            avatarContainer,
            conversation.address
        )

val textContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams =
                LinearLayout.LayoutParams(0, -2, 1f)
        }

        val name = TextView(this).apply {
            text = conversation.displayName
            textSize = 17f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.messages_text_primary))
            maxLines = 1
        }

        val draft = getSharedPreferences(
            "message_drafts",
            MODE_PRIVATE
        ).getString(conversation.threadId, null)

        val preview = TextView(this).apply {
            text = if (!draft.isNullOrBlank()) {
                "Draft: ${draft.replace("\n", " ")}"
            } else {
                conversation.body.replace("\n", " ")
            }
            textSize = 14f
            setTextColor(
                ContextCompat.getColor(
                    this@MainActivity,
                    R.color.messages_text_secondary
                )
            )
            if (!draft.isNullOrBlank()) {
                typeface = android.graphics.Typeface.create(
                    typeface,
                    android.graphics.Typeface.ITALIC
                )
            }
            maxLines = 1
        }

        textContainer.addView(name)
        textContainer.addView(preview)
        row.addView(textContainer)

        val rightContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }

        val time = TextView(this).apply {
            text = formatDate(conversation.date)
            textSize = 12f
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.messages_text_secondary))
        }

        rightContainer.addView(time)

        if (conversation.unreadCount > 0) {
            val unread = TextView(this).apply {
                text = conversation.unreadCount.toString()
                textSize = 12f
                gravity = Gravity.CENTER
                includeFontPadding = false
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        R.color.messages_on_primary
                    )
                )
                setBackgroundResource(R.drawable.bg_unread)
            }

            rightContainer.addView(
                unread,
                LinearLayout.LayoutParams(
                    dp(28),
                    dp(28)
                ).apply {
                    topMargin = dp(6)
                }
            )
        }

        row.addView(rightContainer)

        row.setOnLongClickListener {
            showConversationMenu(row, conversation)
            true
        }

        setupConversationSwipe(row, conversation)

        row.setOnClickListener {
            if (selectionMode) {
                if (selectedThreadIds.contains(conversation.threadId)) {
                    selectedThreadIds.remove(conversation.threadId)
                } else {
                    selectedThreadIds.add(conversation.threadId)
                }

                if (selectedThreadIds.isEmpty()) {
                    exitSelectionMode()
                } else {
                    // Update only this row; don't rebuild the entire conversation list.
                    row.background =
                        if (selectedThreadIds.contains(conversation.threadId)) {
                            conversationSelectionBackground()
                        } else {
                            null
                        }
                    updateSelectionToolbar()
                }
            } else {
                val intent = Intent(this, ConversationActivity::class.java).apply {
                    putExtra("thread_id", conversation.threadId)
                    putExtra("address", conversation.address)
                }
                startActivity(intent)
                overridePendingTransition(R.anim.messages_activity_enter, R.anim.messages_activity_exit)
            }
        }

        conversationList.addView(
            row,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2)
                bottomMargin = dp(2)
            }
        )

        if (animateEntrance) {
            MessagesMotion.animateConversationRow(row, position)
        }
    }

        private fun loadContactPhoto(
        avatarContainer: android.widget.FrameLayout,
        address: String
    ) {
        Thread {
            try {

                /*
                 * Same PhoneLookup approach as the working
                 * LuCiFySy/messages implementation.
                 */
                val lookupUri =
                    Uri.withAppendedPath(
                        ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                        Uri.encode(address)
                    )

                val photoUri =
                    contentResolver.query(
                        lookupUri,
                        arrayOf(
                            ContactsContract.PhoneLookup.PHOTO_URI
                        ),
                        null,
                        null,
                        null
                    )?.use { cursor ->

                        if (cursor.moveToFirst()) {

                            val index =
                                cursor.getColumnIndex(
                                    ContactsContract.PhoneLookup.PHOTO_URI
                                )

                            if (index >= 0) {
                                cursor.getString(index)
                            } else {
                                null
                            }

                        } else {
                            null
                        }
                    }

                if (photoUri.isNullOrBlank()) {
                    return@Thread
                }

                runOnUiThread {

                    try {

                        if (avatarContainer.parent == null) {
                            return@runOnUiThread
                        }

                        val photo =
                            ImageView(this)

                        photo.scaleType =
                            ImageView.ScaleType.CENTER_CROP

                        photo.setImageURI(
                            Uri.parse(photoUri)
                        )

                        if (photo.drawable == null) {
                            return@runOnUiThread
                        }

                        /*
                         * Force Android to clip the actual bitmap
                         * into a circle. This is more reliable than
                         * relying on the ImageView background outline.
                         */
                        if (
                            android.os.Build.VERSION.SDK_INT >=
                            android.os.Build.VERSION_CODES.LOLLIPOP
                        ) {

                            photo.outlineProvider =
                                object :
                                    android.view.ViewOutlineProvider() {

                                    override fun getOutline(
                                        view: android.view.View,
                                        outline: android.graphics.Outline
                                    ) {
                                        outline.setOval(
                                            0,
                                            0,
                                            view.width,
                                            view.height
                                        )
                                    }
                                }

                            photo.clipToOutline = true
                        }

                        /*
                         * Remove the initial avatar.
                         */
                        avatarContainer.removeAllViews()

                        avatarContainer.addView(
                            photo,
                            android.widget.FrameLayout.LayoutParams(
                                dp(48),
                                dp(48)
                            )
                        )

                        /*
                         * Blue glass-style border on top.
                         */
                        val borderView =
                            ImageView(this)

                        borderView.background =
                            GradientDrawable().apply {
                                shape =
                                    GradientDrawable.OVAL

                                setColor(
                                    Color.TRANSPARENT
                                )

                                setStroke(
                                    dp(1),
                                    Color.rgb(
                                        63,
                                        102,
                                        199
                                    )
                                )
                            }

                        avatarContainer.addView(
                            borderView,
                            android.widget.FrameLayout.LayoutParams(
                                dp(48),
                                dp(48)
                            )
                        )

                    } catch (_: Exception) {
                    }
                }

            } catch (_: Exception) {
                /*
                 * Keep the glass initial avatar if the
                 * contact photo cannot be loaded.
                 */
            }

        }.start()
    }

    private fun formatDate(timestamp: Long): String {
        val date = Date(timestamp)
        val now = System.currentTimeMillis()
        val day = 24 * 60 * 60 * 1000L

        return if (now - timestamp < day) {
            SimpleDateFormat(
                "h:mm a",
                Locale.getDefault()
            ).format(date)
        } else {
            SimpleDateFormat(
                "dd/MM/yy",
                Locale.getDefault()
            ).format(date)
        }
    }

    private fun dp(value: Int): Int {
        return (
            value * resources.displayMetrics.density
        ).toInt()
    }
}
