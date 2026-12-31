package io.github.mstajanc.gros.ui.overview

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.mstajanc.gros.AppContainer
import io.github.mstajanc.gros.R
import io.github.mstajanc.gros.domain.AccountBalance
import io.github.mstajanc.gros.domain.BackupReminder
import io.github.mstajanc.gros.domain.BalanceCalculator
import io.github.mstajanc.gros.domain.ListSummary
import io.github.mstajanc.gros.domain.MoneyFormatter
import io.github.mstajanc.gros.domain.Period
import io.github.mstajanc.gros.domain.SignDisplay
import io.github.mstajanc.gros.domain.SlovakDates
import io.github.mstajanc.gros.domain.TotalBalance
import io.github.mstajanc.gros.domain.TransactionFilter
import io.github.mstajanc.gros.domain.TransactionList
import io.github.mstajanc.gros.domain.model.Transaction
import io.github.mstajanc.gros.ui.common.AccountBadgeView
import io.github.mstajanc.gros.ui.common.AdaptiveGrid
import io.github.mstajanc.gros.ui.common.AmountText
import io.github.mstajanc.gros.ui.common.CenteredContent
import io.github.mstajanc.gros.ui.common.GrosCard
import io.github.mstajanc.gros.ui.common.Lookup
import io.github.mstajanc.gros.ui.common.RowStyle
import io.github.mstajanc.gros.ui.common.CircleIconButton
import io.github.mstajanc.gros.ui.common.ScreenHeader
import io.github.mstajanc.gros.ui.common.ScreenPadding
import io.github.mstajanc.gros.ui.common.SecondaryButton
import io.github.mstajanc.gros.ui.common.DayHeader
import io.github.mstajanc.gros.ui.common.TransactionRow
import io.github.mstajanc.gros.ui.common.accountsOfText
import io.github.mstajanc.gros.ui.common.grosViewModel
import io.github.mstajanc.gros.ui.theme.GrosShapes
import io.github.mstajanc.gros.ui.theme.GrosTheme
import java.time.LocalDate
import java.time.YearMonth
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/** Počet posledných transakcií na Prehľade. */
private const val RECENT_COUNT = 5

/** Pri viac ako [MAX_ACCOUNTS] účtoch ukáže Prehľad prvých [FEWER_ACCOUNTS] a tlačidlo Všetky účty. */
private const val MAX_ACCOUNTS = 8
private const val FEWER_ACCOUNTS = 6

data class OverviewState(
    val loaded: Boolean = false,
    val today: LocalDate,
    val total: TotalBalance = TotalBalance(0, 0, 0),
    /** Nearchivované účty v poradí používateľa. */
    val accounts: List<AccountBalance> = emptyList(),
    /** Príjmy a výdavky aktuálneho mesiaca zo všetkých účtov, aj tých mimo súčtu. */
    val month: ListSummary = ListSummary(0, 0, 0),
    val recent: List<Transaction> = emptyList(),
    val lookup: Lookup = Lookup(),
    /** Pruh „Zálohovať“ (G8); `null` = neukazuje sa. */
    val reminder: BackupReminderInfo? = null,
)

/** [lastBackup] `null` = zatiaľ žiadna záloha; inak pred koľkými dňami bola. */
data class BackupReminderInfo(val lastBackup: Boolean, val days: Long)

class OverviewViewModel(container: AppContainer) : ViewModel() {

    private val today = container.today()

    val state: StateFlow<OverviewState> = combine(
        container.accountRepository.observeBalances(),
        container.categoryRepository.observeCategories(),
        container.transactionRepository.observeFiltered(
            TransactionFilter(Period.Month(YearMonth.from(today))),
            categoryIds = null,
        ),
        container.transactionRepository.observeRecent(RECENT_COUNT),
        reminder(container),
    ) { balances, categories, monthTransactions, recent, reminder ->
        OverviewState(
            loaded = true,
            today = container.today(),
            total = BalanceCalculator.total(balances),
            accounts = balances.filter { !it.account.archived },
            month = TransactionList.summarize(monthTransactions),
            recent = recent,
            lookup = Lookup.of(balances.map { it.account }, categories),
            reminder = reminder,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), OverviewState(today = today))

    private fun reminder(container: AppContainer) = combine(
        container.settingsRepository.backupReminderEnabled,
        container.settingsRepository.lastBackupEpochDay,
        container.settingsRepository.firstLaunchEpochDay,
    ) { enabled, last, first ->
        val todayDay = container.today().toEpochDay()
        if (!BackupReminder.shouldShow(enabled, last, first, todayDay)) {
            null
        } else {
            BackupReminderInfo(lastBackup = last != null, days = BackupReminder.daysSince(last, first, todayDay) ?: 0)
        }
    }
}

@Composable
fun OverviewScreen(
    contentPadding: PaddingValues,
    onManageAccounts: () -> Unit,
    onAllTransactions: () -> Unit,
    onAccount: (Long) -> Unit,
    onEdit: (Long) -> Unit,
    onSettings: () -> Unit,
) {
    val viewModel = grosViewModel { container, _ -> OverviewViewModel(container) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    CenteredContent(modifier = Modifier.padding(contentPadding)) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScreenHeader(stringResource(R.string.nav_overview), modifier = Modifier.padding(horizontal = ScreenPadding)) {
                CircleIconButton(R.drawable.ic_settings, stringResource(R.string.settings_open), onSettings)
            }
            if (!state.loaded) return@Column
            state.reminder?.let { BackupBar(it, onBackup = onSettings) }

            TotalCard(state)

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionHeader(stringResource(R.string.overview_accounts), stringResource(R.string.overview_manage), onManageAccounts)
                val all = state.accounts
                val shown = if (all.size > MAX_ACCOUNTS) all.take(FEWER_ACCOUNTS) else all
                AdaptiveGrid(modifier = Modifier.padding(horizontal = ScreenPadding)) {
                    shown.forEach { balance -> AccountTile(balance, onClick = { onAccount(balance.account.id) }) }
                }
                if (shown.size < all.size) {
                    SecondaryButton(
                        stringResource(R.string.overview_all_accounts),
                        onClick = onManageAccounts,
                        modifier = Modifier.padding(horizontal = ScreenPadding).fillMaxWidth(),
                        contentColor = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Column {
                SectionHeader(stringResource(R.string.overview_recent), stringResource(R.string.overview_all), onAllTransactions)
                if (state.recent.isEmpty()) {
                    Text(
                        stringResource(R.string.overview_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = ScreenPadding, vertical = 12.dp),
                    )
                }
                // Bez súčtu dňa: Prehľad ukazuje len posledné transakcie, deň v ňom nemusí byť celý.
                TransactionList.groupByDay(state.recent).forEach { group ->
                    DayHeader(group.date, state.today)
                    group.transactions.forEach { transaction ->
                        TransactionRow(
                            transaction = transaction,
                            lookup = state.lookup,
                            style = RowStyle.LIST,
                            accountFilterId = null,
                            onClick = { onEdit(transaction.id) },
                        )
                    }
                }
            }
        }
    }
}

/** „Spolu“ a pod ním v jednom riadku príjmy a výdavky mesiaca. */
@Composable
private fun TotalCard(state: OverviewState) {
    val month = SlovakDates.monthName(YearMonth.from(state.today))
    val income = MoneyFormatter.format(state.month.incomeCents, SignDisplay.ALWAYS)
    val expenses = MoneyFormatter.format(-state.month.expenseCents)
    GrosCard(modifier = Modifier.padding(horizontal = ScreenPadding)) {
        Text(
            stringResource(
                R.string.overview_total,
                accountsOfText(state.total.includedCount, state.total.activeCount),
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AmountText(MoneyFormatter.format(state.total.totalCents), style = MaterialTheme.typography.displaySmall)
        // TalkBack prečíta aj to, čo zrakom rozlíši farba a znamienko.
        val spoken = stringResource(R.string.overview_income, month) + " " + income + ", " +
            stringResource(R.string.overview_expenses, month) + " " + expenses
        FlowRow(
            modifier = Modifier.padding(top = 4.dp).clearAndSetSemantics { text = AnnotatedString(spoken) },
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                month.replaceFirstChar { it.uppercaseChar() },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AmountText(income, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            AmountText(expenses, style = MaterialTheme.typography.titleSmall, color = GrosTheme.colors.expense)
        }
    }
}

/** Účet v mriežke: štítok alebo obrázok, názov a zostatok. Účet mimo súčtu to má napísané. */
@Composable
private fun AccountTile(balance: AccountBalance, onClick: () -> Unit) {
    val included = balance.account.includeInTotal
    Row(
        modifier = Modifier
            .heightIn(min = 60.dp)
            .clip(GrosShapes.cardMedium)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AccountBadgeView(balance.account.badge, size = 34.dp)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                balance.account.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            AmountText(
                MoneyFormatter.format(balance.balanceCents),
                style = MaterialTheme.typography.titleSmall,
                color = if (included) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!included) {
                Text(
                    stringResource(R.string.accounts_out_of_total),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, action: String, onAction: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = ScreenPadding, end = ScreenPadding - 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f).semantics { heading() })
        Text(
            action,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .clip(GrosShapes.pill)
                .clickable(role = Role.Button, onClick = onAction)
                .padding(horizontal = 8.dp, vertical = 14.dp),
        )
    }
}

/** Nevtieravý pruh pripomienky zálohy (G8); Zálohovať otvorí Nastavenia so zálohou. */
@Composable
private fun BackupBar(info: BackupReminderInfo, onBackup: () -> Unit) {
    Row(
        modifier = Modifier
            .padding(horizontal = ScreenPadding)
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface, GrosShapes.cardMedium)
            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            if (info.lastBackup) stringResource(R.string.overview_backup_days, info.days) else stringResource(R.string.overview_backup_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        SecondaryButton(
            stringResource(R.string.overview_backup_action),
            onClick = onBackup,
            contentColor = MaterialTheme.colorScheme.primary,
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        )
    }
}
