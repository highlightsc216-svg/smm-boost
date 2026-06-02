package com.example.ui.viewmodel

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import com.example.data.database.AppDatabase
import com.example.data.database.UserDao
import com.example.data.database.OrderDao
import com.example.data.database.TransactionDao
import com.example.data.model.PaymentTransaction
import com.example.data.model.SmmOrder
import com.example.data.model.UserAccount
import com.example.data.repository.SmmRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class SmmViewModel(application: Application) : AndroidViewModel(application) {

    private val database: AppDatabase by lazy {
        Room.databaseBuilder(
            application.applicationContext,
            AppDatabase::class.java,
            "smm_panel_database"
        ).fallbackToDestructiveMigration().build()
    }

    private val repository: SmmRepository by lazy {
        SmmRepository(
            database.userDao(),
            database.orderDao(),
            database.transactionDao()
        )
    }

    // Reactive database states
    val activeUser: StateFlow<UserAccount?> by lazy {
        repository.activeUserFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )
    }

    val orders: StateFlow<List<SmmOrder>> by lazy {
        repository.allOrdersFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    val transactions: StateFlow<List<PaymentTransaction>> by lazy {
        repository.allTransactionsFlow.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )
    }

    // Navigation/Panel active tab
    var currentTab by mutableStateOf("New Order")

    // Order input states
    var selectedService by mutableStateOf("Views") // "Views", "Likes", "Followers"
    var enteredQuantity by mutableStateOf("")
    var targetLink by mutableStateOf("")

    // Computed order charge
    val computedPrice: Double
        get() {
            val qty = enteredQuantity.toIntOrNull() ?: return 0.0
            return when (selectedService) {
                "Views" -> qty * (2.0 / 1000.0)
                "Likes" -> qty * (35.0 / 1000.0)
                "Followers" -> qty * (110.0 / 1000.0)
                "Comments" -> qty * (150.0 / 1000.0)
                "Shares" -> qty * (88.0 / 1000.0)
                else -> 0.0
            }
        }

    // Payment/Add Money states
    var enteredUtr by mutableStateOf("")
    var enteredAmountPaid by mutableStateOf("")

    // Status notifications/overlays
    var successOrderOverlay by mutableStateOf<SmmOrder?>(null)
    var successPaymentOverlay by mutableStateOf<PaymentTransaction?>(null)
    var errorMessage by mutableStateOf<String?>(null)
    var successMessage by mutableStateOf<String?>(null)

    // Google Login Selector Visibility
    var isGoogleSelectorOpen by mutableStateOf(false)

    // Regular username / pwd inputs
    var loginUsername by mutableStateOf("")
    var loginPassword by mutableStateOf("")

    // Google accounts selector lists
    val simulatedGoogleAccounts = listOf(
        GoogleAccountMock("Highlight Client", "highlightsc216@gmail.com"),
        GoogleAccountMock("Piyush Gupta", "piyushgupta701@gmail.com"),
        GoogleAccountMock("Social Maker", "maker.social@gmail.com")
    )

    fun loginWithCredentials() {
        if (loginUsername.trim().isEmpty() || loginPassword.trim().isEmpty()) {
            errorMessage = "Please enter both name and password"
            return
        }
        viewModelScope.launch {
            repository.loginUser(loginUsername.trim(), "${loginUsername.trim().lowercase()}@gmail.com")
            successMessage = "Logged in successfully! Welcome ${loginUsername.trim()}!"
            // Reset fields
            loginUsername = ""
            loginPassword = ""
        }
    }

    fun loginWithGoogle(account: GoogleAccountMock) {
        viewModelScope.launch {
            repository.loginUser(account.name, account.email)
            successMessage = "Google Sign In: Welcome ${account.name}!"
            isGoogleSelectorOpen = false
        }
    }

    fun logout() {
        viewModelScope.launch {
            repository.logoutUser()
            currentTab = "New Order"
        }
    }

    fun submitOrder() {
        val user = activeUser.value
        if (user == null) {
            errorMessage = "You must be logged in to order services!"
            return
        }
        val qty = enteredQuantity.toIntOrNull()
        if (qty == null || qty <= 0) {
            errorMessage = "Please enter a valid positive quantity."
            return
        }
        if (targetLink.trim().isEmpty() || !targetLink.contains("http")) {
            errorMessage = "Please enter a valid URL link."
            return
        }

        val price = computedPrice
        if (user.balance < price) {
            errorMessage = "Insufficient wallet balance (Required: ₹${"%.2f".format(price)}, Available: ₹${"%.2f".format(user.balance)}). Please Add Money!"
            return
        }

        viewModelScope.launch {
            // Deduct balance
            val newBalance = user.balance - price
            repository.updateBalance(user.id, newBalance)

            // Save order
            val order = SmmOrder(
                serviceType = selectedService,
                quantity = qty,
                charge = price,
                link = targetLink,
                status = "Completed" // Instant completion for simulated high-fidelity panels
            )
            repository.createOrder(order)
            successOrderOverlay = order

            // Clear inputs
            enteredQuantity = ""
            targetLink = ""
        }
    }

    fun addMoney() {
        val user = activeUser.value
        if (user == null) {
            errorMessage = "You must login first to increase balance."
            return
        }
        val utr = enteredUtr.trim()
        val amount = enteredAmountPaid.toDoubleOrNull()

        if (utr.length != 12 || utr.toLongOrNull() == null) {
            errorMessage = "Please enter a valid 12-digit payment UTR number."
            return
        }
        if (amount == null || amount <= 0.0) {
            errorMessage = "Please enter a valid positive payment amount."
            return
        }

        viewModelScope.launch {
            // Update user balance
            val newBalance = user.balance + amount
            repository.updateBalance(user.id, newBalance)

            // Record transaction
            val tx = PaymentTransaction(
                utr = utr,
                amount = amount,
                status = "Completed"
            )
            repository.recordTransaction(tx)
            successPaymentOverlay = tx

            // Clear inputs
            enteredUtr = ""
            enteredAmountPaid = ""
        }
    }

    fun dismissOverlays() {
        successOrderOverlay = null
        successPaymentOverlay = null
        errorMessage = null
        successMessage = null
    }
}

data class GoogleAccountMock(
    val name: String,
    val email: String
)
