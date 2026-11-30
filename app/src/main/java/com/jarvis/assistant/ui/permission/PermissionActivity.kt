package com.jarvis.assistant.ui.permission

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.jarvis.assistant.R
import com.jarvis.assistant.databinding.ActivityPermissionBinding
import com.jarvis.assistant.util.PermissionHelper
import com.jarvis.assistant.util.ThemeManager

class PermissionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPermissionBinding
    private var currentStep: Int = 1

    // Activity Result Launchers
    private val micLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateAllStates() }
    private val notifLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateAllStates() }
    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateAllStates() }
    private val phoneLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateAllStates() }
    private val contactsLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateAllStates() }
    private val smsLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateAllStates() }
    private val locationLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateAllStates() }
    private val galleryLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateAllStates() }
    private val callManageLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateAllStates() }
    private val bluetoothLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { updateAllStates() }
    private val batchLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { updateAllStates() }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.applyTheme(this)
        super.onCreate(savedInstanceState)
        binding = ActivityPermissionBinding.inflate(layoutInflater)
        setContentView(binding.root)
        ThemeManager.applyDynamicBackground(binding.root)

        setupStepNavigation()
        setupClickListeners()
    }

    override fun onResume() {
        super.onResume()
        updateAllStates()
    }

    private fun setupStepNavigation() {
        binding.btnBack.setOnClickListener {
            if (currentStep == 2) {
                setStep(1)
            } else {
                finish()
            }
        }

        binding.stepProgress1.setOnClickListener { setStep(1) }
        binding.tabStep1.setOnClickListener { setStep(1) }
        binding.stepProgress2.setOnClickListener { setStep(2) }
        binding.tabStep2.setOnClickListener { setStep(2) }

        binding.btnContinueStep1.setOnClickListener {
            setStep(2)
        }

        binding.btnGrantAllStep1.setOnClickListener {
            requestAllMissingRuntimePermissions()
        }

        binding.btnFinishStep2.setOnClickListener {
            Toast.makeText(this, "Permissions configured successfully!", Toast.LENGTH_SHORT).show()
            finish()
        }

        binding.btnOpenAppSettings.setOnClickListener {
            PermissionHelper.openAppSettings(this)
        }
    }

    private fun setStep(step: Int) {
        currentStep = step
        if (step == 1) {
            binding.tvStepIndicator.text = "Step 1 of 2 • Permissions"
            binding.stepProgress1.setBackgroundResource(R.drawable.bg_chip_selected)
            binding.stepProgress2.setBackgroundResource(R.drawable.bg_chip_unselected)
            binding.tabStep1.setTextColor(resolveThemeColor(R.attr.themeAccent))
            binding.tabStep2.setTextColor(resolveThemeColor(R.attr.themeTextMuted))
            binding.layoutStep1.visibility = View.VISIBLE
            binding.layoutStep2.visibility = View.GONE
        } else {
            binding.tvStepIndicator.text = "Step 2 of 2 • Background Access"
            binding.stepProgress1.setBackgroundResource(R.drawable.bg_chip_unselected)
            binding.stepProgress2.setBackgroundResource(R.drawable.bg_chip_selected)
            binding.tabStep1.setTextColor(resolveThemeColor(R.attr.themeTextMuted))
            binding.tabStep2.setTextColor(resolveThemeColor(R.attr.themeAccent))
            binding.layoutStep1.visibility = View.GONE
            binding.layoutStep2.visibility = View.VISIBLE
        }
        binding.nestedScroll.smoothScrollTo(0, 0)
    }

    private fun setupClickListeners() {
        // Step 1: Phone Permissions
        val requestMic = {
            if (!PermissionHelper.hasRecordAudioPermission(this)) {
                micLauncher.launch(Manifest.permission.RECORD_AUDIO)
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardMic.setOnClickListener { requestMic() }
        binding.btnGrantMic.setOnClickListener { requestMic() }

        val requestNotif = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (!PermissionHelper.hasNotificationPermission(this)) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    PermissionHelper.openAppSettings(this)
                }
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardNotif.setOnClickListener { requestNotif() }
        binding.btnGrantNotif.setOnClickListener { requestNotif() }

        val requestCamera = {
            if (!PermissionHelper.hasCameraPermission(this)) {
                cameraLauncher.launch(Manifest.permission.CAMERA)
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardCamera.setOnClickListener { requestCamera() }
        binding.btnGrantCamera.setOnClickListener { requestCamera() }

        val requestPhone = {
            if (!PermissionHelper.hasPhoneCallPermission(this)) {
                phoneLauncher.launch(Manifest.permission.CALL_PHONE)
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardPhone.setOnClickListener { requestPhone() }
        binding.btnGrantPhone.setOnClickListener { requestPhone() }

        val requestContacts = {
            if (!PermissionHelper.hasContactsPermission(this)) {
                contactsLauncher.launch(Manifest.permission.READ_CONTACTS)
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardContacts.setOnClickListener { requestContacts() }
        binding.btnGrantContacts.setOnClickListener { requestContacts() }

        val requestSms = {
            if (!PermissionHelper.hasSmsPermission(this)) {
                smsLauncher.launch(arrayOf(Manifest.permission.SEND_SMS, Manifest.permission.READ_SMS))
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardSms.setOnClickListener { requestSms() }
        binding.btnGrantSms.setOnClickListener { requestSms() }

        val requestLocation = {
            if (!PermissionHelper.hasLocationPermission(this)) {
                locationLauncher.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardLocation.setOnClickListener { requestLocation() }
        binding.btnGrantLocation.setOnClickListener { requestLocation() }

        val requestGallery = {
            if (!PermissionHelper.hasGalleryPermission(this)) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    galleryLauncher.launch(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO))
                } else {
                    galleryLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
                }
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardGallery.setOnClickListener { requestGallery() }
        binding.btnGrantGallery.setOnClickListener { requestGallery() }

        val requestCallManage = {
            if (!PermissionHelper.hasCallManagementPermission(this)) {
                val perms = mutableListOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.READ_CALL_LOG)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    perms.add(Manifest.permission.ANSWER_PHONE_CALLS)
                }
                callManageLauncher.launch(perms.toTypedArray())
            } else {
                PermissionHelper.openAppSettings(this)
            }
        }
        binding.cardCallManage.setOnClickListener { requestCallManage() }
        binding.btnGrantCallManage.setOnClickListener { requestCallManage() }

        val requestBluetooth = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (!PermissionHelper.hasBluetoothPermission(this)) {
                    bluetoothLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                } else {
                    PermissionHelper.openAppSettings(this)
                }
            } else {
                Toast.makeText(this, "Bluetooth access is active", Toast.LENGTH_SHORT).show()
            }
        }
        binding.cardBluetooth.setOnClickListener { requestBluetooth() }
        binding.btnGrantBluetooth.setOnClickListener { requestBluetooth() }

        // Step 2: Background Access
        val requestBattery = {
            PermissionHelper.requestBatteryOptimization(this)
        }
        binding.cardBattery.setOnClickListener { requestBattery() }
        binding.btnGrantBattery.setOnClickListener { requestBattery() }

        val requestOverlay = {
            PermissionHelper.requestOverlayPermission(this)
        }
        binding.cardOverlay.setOnClickListener { requestOverlay() }
        binding.btnGrantOverlay.setOnClickListener { requestOverlay() }

        val requestNotifAccess = {
            PermissionHelper.openNotificationListenerSettings(this)
        }
        binding.cardNotifAccess.setOnClickListener { requestNotifAccess() }
        binding.btnGrantNotifAccess.setOnClickListener { requestNotifAccess() }

        val requestAccessibility = {
            PermissionHelper.openAccessibilitySettings(this)
        }
        binding.cardAccessibility.setOnClickListener { requestAccessibility() }
        binding.btnGrantAccessibility.setOnClickListener { requestAccessibility() }

        val requestAssistant = {
            PermissionHelper.openDefaultAssistantSettings(this)
        }
        binding.cardAssistant.setOnClickListener { requestAssistant() }
        binding.btnGrantAssistant.setOnClickListener { requestAssistant() }
    }

    private fun updateAllStates() {
        // Step 1 Check & Update
        val hasMic = PermissionHelper.hasRecordAudioPermission(this)
        val hasNotif = PermissionHelper.hasNotificationPermission(this)
        val hasCamera = PermissionHelper.hasCameraPermission(this)
        val hasPhone = PermissionHelper.hasPhoneCallPermission(this)
        val hasContacts = PermissionHelper.hasContactsPermission(this)
        val hasSms = PermissionHelper.hasSmsPermission(this)
        val hasLocation = PermissionHelper.hasLocationPermission(this)
        val hasGallery = PermissionHelper.hasGalleryPermission(this)
        val hasCallManage = PermissionHelper.hasCallManagementPermission(this)
        val hasBluetooth = PermissionHelper.hasBluetoothPermission(this)

        setItemState(hasMic, binding.ivCheckMic, binding.btnGrantMic)
        setItemState(hasNotif, binding.ivCheckNotif, binding.btnGrantNotif)
        setItemState(hasCamera, binding.ivCheckCamera, binding.btnGrantCamera)
        setItemState(hasPhone, binding.ivCheckPhone, binding.btnGrantPhone)
        setItemState(hasContacts, binding.ivCheckContacts, binding.btnGrantContacts)
        setItemState(hasSms, binding.ivCheckSms, binding.btnGrantSms)
        setItemState(hasLocation, binding.ivCheckLocation, binding.btnGrantLocation)
        setItemState(hasGallery, binding.ivCheckGallery, binding.btnGrantGallery)
        setItemState(hasCallManage, binding.ivCheckCallManage, binding.btnGrantCallManage)
        setItemState(hasBluetooth, binding.ivCheckBluetooth, binding.btnGrantBluetooth)

        val allStep1Granted = hasMic && hasNotif && hasCamera && hasPhone && hasContacts &&
                hasSms && hasLocation && hasGallery && hasCallManage && hasBluetooth

        if (allStep1Granted) {
            binding.btnGrantAllStep1.text = "ALL PHONE PERMISSIONS GRANTED ✓"
            binding.btnGrantAllStep1.alpha = 0.65f
            binding.btnGrantAllStep1.isEnabled = false
        } else {
            binding.btnGrantAllStep1.text = "GRANT ALL PERMISSIONS"
            binding.btnGrantAllStep1.alpha = 1.0f
            binding.btnGrantAllStep1.isEnabled = true
        }

        // Step 2 Check & Update
        val hasBattery = PermissionHelper.hasBatteryOptimizationPermission(this)
        val hasOverlay = PermissionHelper.hasOverlayPermission(this)
        val hasNotifAccess = PermissionHelper.hasNotificationListenerPermission(this)
        val hasA11y = PermissionHelper.isAccessibilityServiceEnabled(this)
        val hasAssistant = PermissionHelper.isDefaultAssistant(this)

        setItemState(hasBattery, binding.ivCheckBattery, binding.btnGrantBattery)
        setItemState(hasOverlay, binding.ivCheckOverlay, binding.btnGrantOverlay)
        setItemState(hasNotifAccess, binding.ivCheckNotifAccess, binding.btnGrantNotifAccess)
        setItemState(hasA11y, binding.ivCheckAccessibility, binding.btnGrantAccessibility)
        setItemState(hasAssistant, binding.ivCheckAssistant, binding.btnGrantAssistant)
    }

    private fun setItemState(isGranted: Boolean, checkIcon: ImageView, grantBtn: Button) {
        if (isGranted) {
            checkIcon.visibility = View.VISIBLE
            grantBtn.visibility = View.GONE
        } else {
            checkIcon.visibility = View.GONE
            grantBtn.visibility = View.VISIBLE
            grantBtn.text = "Grant"
        }
    }

    private fun requestAllMissingRuntimePermissions() {
        val missing = mutableListOf<String>()
        if (!PermissionHelper.hasRecordAudioPermission(this)) {
            missing.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !PermissionHelper.hasNotificationPermission(this)) {
            missing.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (!PermissionHelper.hasCameraPermission(this)) {
            missing.add(Manifest.permission.CAMERA)
        }
        if (!PermissionHelper.hasPhoneCallPermission(this)) {
            missing.add(Manifest.permission.CALL_PHONE)
        }
        if (!PermissionHelper.hasContactsPermission(this)) {
            missing.add(Manifest.permission.READ_CONTACTS)
        }
        if (!PermissionHelper.hasSmsPermission(this)) {
            missing.add(Manifest.permission.SEND_SMS)
            missing.add(Manifest.permission.READ_SMS)
        }
        if (!PermissionHelper.hasLocationPermission(this)) {
            missing.add(Manifest.permission.ACCESS_FINE_LOCATION)
            missing.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (!PermissionHelper.hasGalleryPermission(this)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                missing.add(Manifest.permission.READ_MEDIA_IMAGES)
                missing.add(Manifest.permission.READ_MEDIA_VIDEO)
            } else {
                missing.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
        }
        if (!PermissionHelper.hasCallManagementPermission(this)) {
            missing.add(Manifest.permission.READ_PHONE_STATE)
            missing.add(Manifest.permission.READ_CALL_LOG)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                missing.add(Manifest.permission.ANSWER_PHONE_CALLS)
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !PermissionHelper.hasBluetoothPermission(this)) {
            missing.add(Manifest.permission.BLUETOOTH_CONNECT)
        }

        if (missing.isNotEmpty()) {
            batchLauncher.launch(missing.toTypedArray())
        } else {
            Toast.makeText(this, "All standard permissions are already granted!", Toast.LENGTH_SHORT).show()
            setStep(2)
        }
    }

    private fun resolveThemeColor(attribute: Int): Int {
        val value = android.util.TypedValue()
        theme.resolveAttribute(attribute, value, true)
        return value.data
    }
}
