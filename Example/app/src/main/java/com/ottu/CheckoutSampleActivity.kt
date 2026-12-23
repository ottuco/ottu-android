package com.ottu

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.view.ViewGroup.MarginLayoutParams
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.ottu.checkout.Checkout
import com.ottu.checkout.R as OttuR
import com.ottu.checkout.data.model.localization.PayButtonText
import com.ottu.checkout.data.model.payment.CardVerificationResult
import com.ottu.checkout.network.model.payment.TransactionDetails
import com.ottu.checkout.ui.theme.CheckoutTheme
import com.ottu.checkout.ui.payment.view.PaymentButton
import com.ottu.databinding.ActivityCheckoutSampleBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val TAG = "CheckoutSampleActivity"

class CheckoutSampleActivity : AppCompatActivity() {

    private var binding: ActivityCheckoutSampleBinding? = null

    private val amount by lazy { intent.extras?.getDouble(AMOUNT_PARAM) }
    private val merchantId by lazy { intent.extras?.getString(MERCHANT_ID_PARAM) }
    private val apiKey by lazy { intent.extras?.getString(API_KEY_PARAM) }
    private val showPaymentDetails by lazy {
        intent.extras?.getBoolean(
            SHOW_PAYMENT_DETAILS_PARAM, true
        ) ?: true
    }
    private val sessionId by lazy { intent.extras?.getString(SESSION_ID_PARAM) }

    private val appearanceLight by lazy {
        intent.extras?.getParcelable(
            THEME_APPEARANCE_LIGHT_PARAM,
        ) as? CheckoutTheme.Appearance?
    }

    private val appearanceDark by lazy {
        intent.extras?.getParcelable(
            THEME_APPEARANCE_DARK_PARAM,
        ) as? CheckoutTheme.Appearance?
    }

    private val formsOfPayment by lazy {
        intent.extras?.getParcelableArrayList<Checkout.FormsOfPayment>(
            FORMS_OF_PAYMENT_PARAM
        )
    }

    private val setupPreload by lazy {
        intent.extras?.getParcelable<TransactionDetails>(
            SETUP_PAYLOAD_PARAM
        )
    }

    private val displaySettings by lazy {
        intent.extras?.getParcelable(PAYMENT_OPTION_SETTINGS_PARAM)
            ?: Checkout.PaymentOptionsDisplaySettings.DEFAULT
    }

    private val withCrash by lazy {
        intent.extras?.getBoolean(
            WITH_CRASH_PARAM, false
        ) ?: false
    }

    private val withFailPaymentValidation by lazy {
        intent.extras?.getBoolean(
            WITH_FAIL_PAYMENT_VALIDATION, false
        ) ?: false
    }

    private val useCustomStrings by lazy {
        intent.extras?.getBoolean(
            USE_CUSTOM_STRINGS, false
        ) ?: false
    }

    private val useJetpackCompose by lazy {
        intent.extras?.getBoolean(
            USE_JETPACK_COMPOSE_PARAM, false
        ) ?: false
    }

    private val splitPayButton by lazy {
        intent.extras?.getBoolean(
            SPLIT_PAY_BUTTON_PARAM, false
        ) ?: false
    }

    private val checkoutFragmentState = mutableStateOf<Fragment?>(null)

    private val scope = CoroutineScope(Dispatchers.Main)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)

        if (useJetpackCompose) {
            val composeView = ComposeView(this).apply {
                setContent {
                    CheckoutSampleScreen(
                        checkoutFragment = checkoutFragmentState.value,
                        splitPayButton = splitPayButton,
                    )
                }
            }
            setContentView(composeView)
        } else {
            binding = ActivityCheckoutSampleBinding.inflate(layoutInflater)
            setContentView(binding?.root)
            setupViews()
            binding?.root?.let {
                ViewCompat.setOnApplyWindowInsetsListener(it) { v, windowInsets ->
                    val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
                    v.updateLayoutParams<MarginLayoutParams> {
                        leftMargin = insets.left
                        bottomMargin = insets.bottom
                        rightMargin = insets.right
                        topMargin = insets.top
                    }

                    WindowInsetsCompat.CONSUMED
                }
            }
        }

        // After Android ends the app in the background, the SDK closes its old screens, so start again.
        if (savedInstanceState == null || !Checkout.isInitialized) {
            initSdk()
        }

        if (withCrash) {
            scope.launch {
                delay(20_000)
                throw RuntimeException("This is a test app crash + ${Math.random()}")
            }
        }
    }

    private fun setupViews() {
        binding?.apply {
            val splitPayButton = intent.getBooleanExtra(SPLIT_PAY_BUTTON_PARAM, false)
            nestedWidget.root.isVisible = splitPayButton

            val parent = checkoutContent
            val paymentButton = PaymentButton(this@CheckoutSampleActivity).apply {
                id = ViewCompat.generateViewId()
            }
            val paymentButtonParams = ConstraintLayout.LayoutParams(
                ConstraintLayout.LayoutParams.MATCH_PARENT,
                ConstraintLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topToBottom = if (splitPayButton) R.id.switchUiMode else OttuR.id.ottu_checkout_container
                startToStart = ConstraintLayout.LayoutParams.PARENT_ID
                endToEnd = ConstraintLayout.LayoutParams.PARENT_ID
                topMargin = (20 * resources.displayMetrics.density).toInt()
            }
            parent.addView(paymentButton, paymentButtonParams)

            if (splitPayButton) {
                ottuCheckoutContainer.updateLayoutParams<ConstraintLayout.LayoutParams> {
                    topToBottom = paymentButton.id
                }
                tvBelowContent.updateLayoutParams<ConstraintLayout.LayoutParams> {
                    topToBottom = nestedWidget.root.id
                }
            } else {
                tvBelowContent.updateLayoutParams<ConstraintLayout.LayoutParams> {
                    topToBottom = paymentButton.id
                }
            }

            switchUiMode.setOnCheckedChangeListener { _, isChecked ->
                Log.e(TAG, "setupViews, switchUiMode, is checked: $isChecked")
                if (isChecked) {
                    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES)
                } else {
                    AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO)
                }
            }
        }
    }

    private fun initSdk() {
        if (merchantId.isNullOrEmpty()) {
            Toast.makeText(this, "Merchant ID cannot be null or empty", Toast.LENGTH_SHORT).show()
            return
        }

        if (apiKey.isNullOrEmpty()) {
            Toast.makeText(this, "API Key cannot be null or empty", Toast.LENGTH_SHORT).show()
            return
        }

        if (amount == null || amount!! <= 0) {
            Toast.makeText(this, "Amount cannot be null or <= 0", Toast.LENGTH_SHORT).show()
            return
        }

        if (sessionId.isNullOrEmpty()) {
            Toast.makeText(this, "SessionId cannot be null or <= 0", Toast.LENGTH_SHORT).show()
            return
        }

        initSdk(sessionId!!, formsOfPayment, withFailPaymentValidation, useCustomStrings)
    }

    private fun initSdk(
        sessionId: String,
        formsOfPayment: List<Checkout.FormsOfPayment>?,
        failPaymentValidation: Boolean,
        useCustomStrings: Boolean,
    ) {
        val theme = getCheckoutTheme()

        val builder = Checkout.Builder(merchantId!!, sessionId, apiKey!!, amount!!)
            .displaySettings(displaySettings).formsOfPayments(formsOfPayment).theme(theme)
            .logger(Checkout.Logger.INFO).build()

        if (Checkout.isInitialized) {
            Checkout.release()
        }

        lifecycleScope.launch {
            runCatching {
                Checkout.init(
                    context = this@CheckoutSampleActivity,
                    builder = builder,
                    isSplitPayButton = true,
                    setupPreload = setupPreload,
                    successCallback = {
                        Log.e(TAG, "successCallback: $it")
                        setResult(RESULT_OK)
                        showResultDialog(it)
                    },
                    cancelCallback = {
                        Log.e(TAG, "cancelCallback: $it")
                        showResultDialog(it)
                    },
                    errorCallback = { errorData, throwable ->
                        Log.e(TAG, "errorCallback: $errorData")
                        showResultDialog(errorData, throwable)
                    },
                    verifyPayment = { payload ->
                        Log.d(TAG, "initSdk, verifyPayment, payload: $payload")
                        delay(2000)
                        if (failPaymentValidation) CardVerificationResult.Failure(
                            getString(R.string.prepayment_failure_message)
                        ) else CardVerificationResult.Success()
                    },
                    payButtonText = if (useCustomStrings) PayButtonText(
                        en = "Checkout",
                        ar = "الدفع"
                    ) else null,
                )
            }.onSuccess {
                if (useJetpackCompose) {
                    checkoutFragmentState.value = it
                } else {
                    supportFragmentManager.beginTransaction()
                        .replace(OttuR.id.ottu_checkout_container, it)
                        .commit()
                }
            }.onFailure {
                showErrorDialog(it)
            }
        }
    }

    private fun getCheckoutTheme(): CheckoutTheme {
        return CheckoutTheme(
            uiMode = CheckoutTheme.UiMode.AUTO,
            showPaymentDetails = showPaymentDetails,
            appearanceLight = appearanceLight,
            appearanceDark = appearanceDark,
        )
    }

    private fun showResultDialog(result: JSONObject?, throwable: Throwable? = null) {
        val sb = StringBuilder()

        result?.let {
            sb.apply {
                append(("Status : " + result.opt("status")) + "\n")
                append(("Message : " + result.opt("message")) + "\n")
                append(("Session id : " + result.opt("session_id")) + "\n")
                append(("operation : " + result.opt("operation")) + "\n")
                append(("Reference number : " + result.opt("reference_number")) + "\n")
                append(("Challenge Occurred : " + result.opt("challenge_occurred")) + "\n")
                append(("Form of payment: " + result.opt("form_of_payment")) + "\n")
            }
        } ?: run {
            sb.append(throwable?.message ?: "Unknown Error")
        }

        AlertDialog.Builder(this).setTitle("Order Information").setMessage(sb).setPositiveButton(
            android.R.string.ok
        ) { dialog, which ->
            dialog.dismiss()
        }.show()
    }

    private fun showErrorDialog(throwable: Throwable? = null) {
        if (throwable is SecurityException) return

        AlertDialog.Builder(this).setTitle(R.string.failed)
            .setMessage(throwable?.message ?: "Unknown Error").setPositiveButton(
                android.R.string.ok
            ) { dialog, which ->
                finish()
                dialog.dismiss()
            }.show()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        if (isFinishing) {
            Checkout.release()
        }
    }

    companion object {
        private const val AMOUNT_PARAM = "AMOUNT_PARAM"
        private const val MERCHANT_ID_PARAM = "MERCHANT_ID_PARAM"
        private const val API_KEY_PARAM = "API_KEY_PARAM"
        private const val CUSTOMER_ID_PARAM = "CUSTOMER_ID_PARAM"
        private const val SESSION_ID_PARAM = "SESSION_ID_PARAM"
        private const val FORMS_OF_PAYMENT_PARAM = "FORMS_OF_PAYMENT_PARAM"
        private const val SHOW_PAYMENT_DETAILS_PARAM = "SHOW_PAYMENT_DETAILS_PARAM"
        private const val SETUP_PAYLOAD_PARAM = "SETUP_PAYLOAD_PARAM"
        private const val PAYMENT_OPTION_SETTINGS_PARAM = "PAYMENT_OPTION_SETTINGS_PARAM"
        private const val THEME_APPEARANCE_LIGHT_PARAM = "THEME_APPEARANCE_LIGHT_PARAM"
        private const val THEME_APPEARANCE_DARK_PARAM = "THEME_APPEARANCE_DARK_PARAM"
        private const val WITH_CRASH_PARAM = "WITH_CRASH_PARAM"
        private const val WITH_FAIL_PAYMENT_VALIDATION = "WITH_FAIL_PAYMENT_VALIDATION"
        private const val USE_CUSTOM_STRINGS = "USE_CUSTOM_STRINGS"
        private const val SPLIT_PAY_BUTTON_PARAM = "SHOW_NESTED_WIDGET_PARAM"
        private const val USE_JETPACK_COMPOSE_PARAM = "USE_JETPACK_COMPOSE_PARAM"

        fun openActivity(
            context: Context,
            sessionId: String,
            amount: Double,
            merchantId: String,
            apiKey: String,
            customerId: String?,
            formsOfPayment: ArrayList<Checkout.FormsOfPayment>?,
            showPaymentDetails: Boolean,
            preloadPayload: TransactionDetails? = null,
            displaySettings: Checkout.PaymentOptionsDisplaySettings? = null,
            useCustomStrings: Boolean,
            appearanceLight: CheckoutTheme.Appearance? = null,
            appearanceDark: CheckoutTheme.Appearance? = null,
            withCrash: Boolean = false,
            failPaymentValidation: Boolean = false,
            splitPayButton: Boolean = false,
            useJetpackCompose: Boolean = false,
            resultLauncher: ActivityResultLauncher<Intent>? = null,
        ) {
            val intent = Intent(context, CheckoutSampleActivity::class.java).apply {
                putExtra(AMOUNT_PARAM, amount)
                putExtra(MERCHANT_ID_PARAM, merchantId)
                putExtra(API_KEY_PARAM, apiKey)
                putExtra(SESSION_ID_PARAM, sessionId)
                putExtra(CUSTOMER_ID_PARAM, customerId)
                putExtra(SHOW_PAYMENT_DETAILS_PARAM, showPaymentDetails)
                putParcelableArrayListExtra(FORMS_OF_PAYMENT_PARAM, formsOfPayment)
                putExtra(SETUP_PAYLOAD_PARAM, preloadPayload)
                putExtra(PAYMENT_OPTION_SETTINGS_PARAM, displaySettings)
                putExtra(THEME_APPEARANCE_LIGHT_PARAM, appearanceLight)
                putExtra(THEME_APPEARANCE_DARK_PARAM, appearanceDark)
                putExtra(WITH_CRASH_PARAM, withCrash)
                putExtra(WITH_FAIL_PAYMENT_VALIDATION, failPaymentValidation)
                putExtra(USE_CUSTOM_STRINGS, useCustomStrings)
                putExtra(SPLIT_PAY_BUTTON_PARAM, splitPayButton)
                putExtra(USE_JETPACK_COMPOSE_PARAM, useJetpackCompose)
            }

            if (resultLauncher != null) {
                resultLauncher.launch(intent)
            } else {
                context.startActivity(intent)
            }
        }
    }
}
