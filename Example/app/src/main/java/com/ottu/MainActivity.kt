package com.ottu

import android.content.Context
import android.os.Bundle
import android.text.InputFilter
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.MarginLayoutParams
import android.view.inputmethod.InputMethodManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.ottu.checkout.Checkout
import com.ottu.checkout.data.model.payment.AutoDebitAgreement
import com.ottu.checkout.data.model.payment.PayloadPaymentType
import com.ottu.checkout.network.model.payment.TransactionDetails
import com.ottu.checkout.ui.theme.CheckoutTheme
import com.ottu.checkout.ui.util.setOnSingleClickListener
import com.ottu.customization.ThemeCustomizationActivityResultContract
import com.ottu.databinding.ActivityMainBinding
import com.ottu.network.BrandingOption
import com.ottu.network.BrandingOptionsRequest
import com.ottu.network.BrandingPaymentMethods
import com.ottu.network.CreateTransactionRequest
import com.ottu.network.SessionResponse
import com.ottu.network.retrofit
import com.ottu.network.services
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.util.Locale

private const val TAG = "MainActivity"

class MainActivity : AppCompatActivity() {

    private var binding: ActivityMainBinding? = null

    private var amount = 10.0

    private var merchantId = BuildConfig.MERCHANT_ID

    private var apiKey = BuildConfig.API_KEY

    private var customerId: String? = "john2"
    private var currencyCode = "KWD"

    // private var currencyCode = "BHD"
    private var transactionType = "e_commerce"

    private var customerFirstName = "John"
    private var customerLastName = "Smith"
    private var customerEmail = "${customerId}@${merchantId}"
    private val billingCountry = "KW"
    private val billingCity = "Kuwait City"

    // STC phone number:
//    private var customerPhone: String? = "966557877988"

    // URPay phone number:
//    private var customerPhone: String? = "966563154349"

    // Tamara phone number:
    private var customerPhone: String? = "99459272"

    private val languages = Checkout.Language.supportedLanguages
    private var selectedLanguage: Checkout.Language =
        Checkout.Language.valueOf(Locale.getDefault().language)
    private var currentSessionId: String? = null
    private var currentPreloadPayload: TransactionDetails? = null
    private var currentThemeAppearancePair: Pair<CheckoutTheme.Appearance?, CheckoutTheme.Appearance?>? =
        null

    private val pgCodes = mutableListOf(
        PgCodeItem("mpgs-testing"),
        PgCodeItem("knet-staging"),
        PgCodeItem("jamiawallet"),
        PgCodeItem("cod"),
        PgCodeItem("benefit"),
        PgCodeItem("benefitpay"),
//        PgCodeItem("benefit-direct"),
//        PgCodeItem("pg_alphabulk"),
        PgCodeItem("stc_pay"),
        PgCodeItem("nbk-mpgs"),
//        PgCodeItem("urpay"),
        PgCodeItem("tamara"),
        PgCodeItem("tabby"),
        PgCodeItem("tap_pg"),
        PgCodeItem("ottu_sdk"),
        PgCodeItem("cs"),
        PgCodeItem("muscatbank_demo", false),
    )

    private val themeCustomizationActivityResultLauncher =
        registerForActivityResult(ThemeCustomizationActivityResultContract()) { appearancePair ->
            this.currentThemeAppearancePair = appearancePair
        }

    private val checkoutActivityResultLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                currentSessionId = null
                currentPreloadPayload = null
                binding?.etSessionId?.text = null
                binding?.btnPay?.isEnabled = false
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.enableEdgeToEdge(window)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding?.root)

        binding?.setupViews()

        binding?.root?.let {
            ViewCompat.setOnApplyWindowInsetsListener(it) { v, windowInsets ->
                val insets = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.updateLayoutParams<MarginLayoutParams> {
                    leftMargin = insets.left
                    bottomMargin = insets.bottom
                    rightMargin = insets.right
                    topMargin = insets.top
                }

                // Return CONSUMED if you don't want the window insets to keep passing
                // down to descendant views.
                WindowInsetsCompat.CONSUMED
            }
        }
    }

    private fun ActivityMainBinding.setupViews() {
        btnPay.isEnabled = currentSessionId != null

        // A session can also be created elsewhere and pasted in. It has no preload payload,
        // so the SDK fetches the session details itself.
        etSessionId.doAfterTextChanged { text ->
            val sessionId = text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            if (sessionId != currentSessionId) {
                currentSessionId = sessionId
                currentPreloadPayload = null
            }
            btnPay.isEnabled = sessionId != null
        }

        spLanguage.adapter = ArrayAdapter(
            this@MainActivity,
            android.R.layout.simple_spinner_dropdown_item,
            languages.map { it.name }
        )
        spLanguage.setSelection(languages.indexOf(selectedLanguage))
        spLanguage.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(
                parent: AdapterView<*>?,
                view: View?,
                position: Int,
                id: Long,
            ) {
                selectedLanguage = languages[position]
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        etAmount.setText(amount.toString())
        etCurrencyCode.setText(currencyCode)
        etMerchantId.setText(merchantId)
        etApiKey.setText(apiKey)
        etCustomerId.setText(customerId)
        etPhone.setText(customerPhone)
        etEmail.setText(customerEmail)
        etCardExpire.filters = arrayOf(
            InputFilter.LengthFilter(3), InputFilter { source, _, _, dest, dstart, dend ->
                val newText = dest.replaceRange(dstart, dend, source.toString()).toString()
                val num = newText.toIntOrNull() ?: return@InputFilter ""
                if (num in 1..365) null else ""
            }
        )

        cbPaymentOptionMode.setOnCheckedChangeListener { buttonView, isChecked ->
            tilPaymentListVisibleItems.isEnabled = isChecked
        }

        cbNoFormsOfPayment.setOnCheckedChangeListener { buttonView, isChecked ->
            if (isChecked) {
                cbGooglePay.isChecked = false
                cbFlexMethods.isChecked = false
                cbStcPay.isChecked = false
                cbRedirect.isChecked = false
                cbTokenPay.isChecked = false
                cbCardOnsite.isChecked = false
                cbUrpay.isChecked = false
            }
        }

        listOf(
            cbGooglePay,
            cbFlexMethods,
            cbStcPay,
            cbRedirect,
            cbTokenPay,
            cbCardOnsite,
            cbUrpay
        ).forEach {
            it.setOnCheckedChangeListener { buttonView, isChecked ->
                if (isChecked) {
                    cbNoFormsOfPayment.isChecked = false
                }
            }
        }

        pgCodesContainer.removeAllViews()
        pgCodes.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this@MainActivity).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            }
            rowItems.forEach {
                val view = MaterialCheckBox(this@MainActivity).apply {
                    layoutParams =
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    text = it.value
                    isChecked = it.isChecked
                    setOnCheckedChangeListener { view, isChecked ->
                        val index = pgCodes.indexOfFirst { code -> code.value == it.value }
                        val toUpdate = pgCodes[index]
                        pgCodes[index] = toUpdate.copy(isChecked = isChecked)
                    }
                }
                row.addView(view)
            }
            pgCodesContainer.addView(row)
        }

        btnThemeCustomization.setOnSingleClickListener {
            themeCustomizationActivityResultLauncher.launch(Unit)
        }

        btnGetSession.setOnSingleClickListener {

            amount = etAmount.text.toString().toDouble()
            currencyCode = etCurrencyCode.text.toString()
            merchantId = etMerchantId.text.toString()
            apiKey = etApiKey.text.toString()
            customerId = etCustomerId.text.toString()
            customerPhone = etPhone.text.toString()
            customerEmail = etEmail.text.toString().trim()

            if (customerId?.isEmpty() == true) {
                customerId = null
            }

            if (merchantId.isEmpty()) {
                Toast.makeText(
                    this@MainActivity,
                    "Merchant ID cannot be null or empty",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnSingleClickListener
            }

            if (apiKey.isEmpty()) {
                Toast.makeText(
                    this@MainActivity,
                    "API Key cannot be null or empty",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnSingleClickListener
            }

            if (currencyCode.isEmpty()) {
                Toast.makeText(
                    this@MainActivity,
                    "Currency Code cannot be null or empty",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnSingleClickListener
            }

            if (amount <= 0) {
                Toast.makeText(
                    this@MainActivity,
                    "Amount cannot be null or <= 0",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnSingleClickListener
            }

            if (customerPhone?.isEmpty() == true) {
                customerPhone = null
            }

            fetchSession {
                Log.d("MainActivity", "session: ${it.session_id}")
                this@MainActivity.currentSessionId = it.session_id
                this@MainActivity.currentPreloadPayload = it.sdk_setup_preload_payload
                etSessionId.setText(it.session_id)
                btnPay.isEnabled = true
            }
        }

        btnPay.setOnSingleClickListener {
            root.hideSoftKeyboard()
            // With a pasted session, Get Session Id has not read these fields yet.
            amount = etAmount.text.toString().toDoubleOrNull() ?: 0.0
            merchantId = etMerchantId.text.toString().trim()
            apiKey = etApiKey.text.toString().trim()
            val useCustomStrings = binding?.cbUseCustomText?.isChecked == true
            val formsOfPayment = getFormsOfPayment()

            if (formsOfPayment?.isEmpty() == true) {
                Toast.makeText(
                    this@MainActivity,
                    "Forms Of Payment cannot be empty",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnSingleClickListener
            }

            this@MainActivity.currentSessionId?.let {
                CheckoutSampleActivity.openActivity(
                    this@MainActivity,
                    it,
                    amount,
                    merchantId,
                    apiKey,
                    customerId,
                    formsOfPayment,
                    cbShowPaymentDetails.isChecked,
                    currentPreloadPayload,
                    getPaymentOptionSettings(),
                    useCustomStrings,
                    currentThemeAppearancePair?.first,
                    currentThemeAppearancePair?.second,
                    cbCrash.isChecked,
                    cbFailMerchantPaymentValidation.isChecked,
                    splitPayButton = cbSplitPayButton.isChecked,
                    useJetpackCompose = cbUseJetpackCompose.isChecked,
                    resultLauncher = checkoutActivityResultLauncher,
                )
            }
        }
    }

    private fun fetchSession(
        session: (SessionResponse) -> Unit,
    ) {
        lifecycleScope.launch {
            val fetchSessionIdBuilder =
                MaterialAlertDialogBuilder(this@MainActivity).apply {
                    setMessage("Fetching Session Id")
                    setCancelable(false)
                }

            val fetchSessionIdDialog = fetchSessionIdBuilder.show()

            val sessionResponse =
                async { getSession(amount, merchantId, apiKey, customerId) }.await()

            fetchSessionIdDialog.dismiss()

            sessionResponse?.let {
                session(it)
            } ?: run {
                MaterialAlertDialogBuilder(this@MainActivity).apply {
                    setMessage("Cannot fetch Session Id")
                }.show()
            }
        }
    }

    private suspend fun getSession(
        amount: Double,
        merchantId: String,
        apiKey: String,
        customerId: String?,
    ): SessionResponse? {
        val services = retrofit(merchantId, apiKey).services()

        val language = selectedLanguage.name
        val pgCodes = pgCodes.filter { it.isChecked }.map { it.value }

        Log.d(TAG, "getSession, with language: $language")

        return try {
            val payloadPaymentType = if (binding?.cbAutoDebit?.isChecked == true
            ) PayloadPaymentType.AUTO_DEBIT else null
            val request = CreateTransactionRequest(
                amount = amount.toString(),
                currency_code = currencyCode,
                pg_codes = pgCodes,
                type = transactionType,
                customer_id = customerId,
                customer_phone = customerPhone,
                include_sdk_setup_preload = binding?.cbPreloadPayload?.isChecked ?: false,
                language = language,
                customer_first_name = customerFirstName,
                customer_last_name = customerLastName,
                customer_email = customerEmail,
                billing_address = CreateTransactionRequest.BillingAddress(
                    country = billingCountry,
                    city = billingCity,
                    line1 = "something"
                ),
                card_acceptance_criteria = binding?.etCardExpire?.text?.takeIf { it.isNotEmpty() }
                    ?.let {
                        CreateTransactionRequest.CardAcceptanceCriteria(it.toString().toInt())
                    },
                payment_type = payloadPaymentType,
                agreement = if (payloadPaymentType == PayloadPaymentType.AUTO_DEBIT) AutoDebitAgreement.default() else null,
                extra = CreateTransactionRequest.PaymentDescription("pd"),
                branding_options = BrandingOptionsRequest(
                    paymentMethods = BrandingPaymentMethods(
                        mpgs = BrandingOption(
                            text = "Branding text for cod",
                            color = "#92CC00",
                            fontWeight = 400
                        )
                    )
                )
            )

            if (pgCodes.isNotEmpty()) {
                val paymentMethods = BrandingPaymentMethods()
                request.branding_options = BrandingOptionsRequest(
                    paymentMethods = paymentMethods
                )

                if (pgCodes.contains("knet-staging")) {
                    paymentMethods.knetStaging = BrandingOption(
                        text = "Branding text for KNet",
                        color = "#009DCC",
                        fontWeight = 700
                    )
                }

                if (pgCodes.contains("cod")) {
                    paymentMethods.cod = BrandingOption(
                        text = "Branding text for cod",
                        color = "#92CC00",
                        fontWeight = 400
                    )
                }

                if (pgCodes.contains("mpgs-testing")) {
                    paymentMethods.mpgs = BrandingOption(
                        text = "Branding text for cod",
                        color = "#92CC00",
                        fontWeight = 300
                    )
                }

                if (pgCodes.contains("cs")) {
                    paymentMethods.cs = BrandingOption(
                        text = "Branding text for cs",
                        color = "#5F9EA0",
                        fontWeight = 400
                    )
                }

                if (pgCodes.contains("nbk-mpgs")) {
                    paymentMethods.nbk_mpgs = BrandingOption(
                        text = "Branding text for nbk-mpgs",
                        color = "#6B8E23",
                        fontWeight = 800
                    )
                }

                if (pgCodes.contains("tap_pg")) {
                    paymentMethods.tap_pg = BrandingOption(
                        text = "Branding text for tap_pg",
                        color = "#FF4500",
                        fontWeight = 600
                    )
                }

                if (pgCodes.contains("ottu_sdk")) {
                    paymentMethods.ottu_sdk = BrandingOption(
                        text = "Branding text for tap_pg",
                        color = "#C71585",
                        fontWeight = 300
                    )
                }
                if (pgCodes.contains("benefitpay")) {
                    paymentMethods.benefitpay = BrandingOption(
                        text = "Branding Benefit pay",
                        color = "#C71585",
                        fontWeight = 300
                    )
                }
            }

            services?.createTransaction(language, request)
        } catch (throwable: Throwable) {
            throwable.printStackTrace()
            null
        }
    }

    private fun getFormsOfPayment(): ArrayList<Checkout.FormsOfPayment>? {
        val formsOfPayment = arrayListOf<Checkout.FormsOfPayment>()

        binding?.apply {
            if (cbGooglePay.isChecked) {
                formsOfPayment.add(Checkout.FormsOfPayment.GooglePay)
            }

            if (cbFlexMethods.isChecked) {
                formsOfPayment.add(Checkout.FormsOfPayment.FlexMethods)
            }

            if (cbStcPay.isChecked) {
                formsOfPayment.add(Checkout.FormsOfPayment.StcPay)
            }

            if (cbTokenPay.isChecked) {
                formsOfPayment.add(Checkout.FormsOfPayment.TokenPay)
            }

            if (cbRedirect.isChecked) {
                formsOfPayment.add(Checkout.FormsOfPayment.Redirect)
            }

            if (cbCardOnsite.isChecked) {
                formsOfPayment.add(Checkout.FormsOfPayment.CardOnsite)
            }

//            if (cbUrpay.isChecked) {
//                formsOfPayment.add(Checkout.FormsOfPayment.URPay)
//            }
        }

        return if (binding?.cbNoFormsOfPayment?.isChecked == true) null else formsOfPayment
    }

    private fun getPaymentOptionSettings(): Checkout.PaymentOptionsDisplaySettings {
        val mode = if (binding?.cbPaymentOptionMode?.isChecked == true) {
            Checkout.PaymentOptionsDisplaySettings.PaymentOptionsDisplayMode.List(
                binding?.etPaymentListVisibleItems
                    ?.text?.toString()?.toIntOrNull() ?: 5
            )
        } else {
            Checkout.PaymentOptionsDisplaySettings.PaymentOptionsDisplayMode.BottomSheet
        }

        return Checkout.PaymentOptionsDisplaySettings(
            mode,
            binding?.etSelectedPgCode?.text?.toString()
        )
    }

    private fun View.hideSoftKeyboard() {
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(windowToken, 0)
    }
}
