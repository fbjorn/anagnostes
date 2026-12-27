package cc.fbjorn.anagnostes.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookReadingTime
import cc.fbjorn.anagnostes.data.db.ReadingSessionDao
import cc.fbjorn.anagnostes.ui.appViewModel
import cc.fbjorn.anagnostes.ui.components.BookCover
import cc.fbjorn.anagnostes.ui.components.MessagePane
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import java.util.Calendar

/** Time spent reading, in milliseconds, over the periods the screen shows. */
data class ReadingTotals(val today: Long, val week: Long, val month: Long, val year: Long, val allTime: Long)

/** A book opened just for a look is not listed; its time still counts in the totals. */
private const val MIN_BOOK_TIME = 5 * 60_000L

data class StatsState(val totals: ReadingTotals, val books: List<BookReadingTime>)

class StatsViewModel(sessions: ReadingSessionDao) : ViewModel() {
    // Period starts are taken when the screen opens; a screen kept open past midnight is a corner case not worth a timer.
    private val today = startOf(Calendar.DAY_OF_MONTH)
    private val week = startOf(Calendar.DAY_OF_WEEK)
    private val month = startOf(Calendar.MONTH)
    private val year = startOf(Calendar.YEAR)

    val state = combine(
        sessions.observeSince(minOf(week, year)),
        sessions.observeTotal(),
        sessions.observeByBook(),
    ) { recent, total, books ->
        fun since(from: Long) = recent.filter { it.startedAt >= from }.sumOf { it.duration }
        StatsState(ReadingTotals(since(today), since(week), since(month), since(year), total), books.filter { it.total >= MIN_BOOK_TIME })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private companion object {
        /** Midnight at the start of the current day, week (as the locale counts weeks), month or year. */
        fun startOf(field: Int): Long = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            when (field) {
                Calendar.DAY_OF_WEEK -> set(Calendar.DAY_OF_WEEK, firstDayOfWeek).also {
                    // Setting the day of week may jump forward; the week must start today or earlier.
                    if (timeInMillis > System.currentTimeMillis()) add(Calendar.WEEK_OF_YEAR, -1)
                }
                Calendar.MONTH -> set(Calendar.DAY_OF_MONTH, 1)
                Calendar.YEAR -> set(Calendar.DAY_OF_YEAR, 1)
            }
        }.timeInMillis
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen() {
    val vm = appViewModel { StatsViewModel(it.database.readingSessions()) }
    val state by vm.state.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.stats_title)) })
        },
    ) { padding ->
        val s = state ?: return@Scaffold
        if (s.totals.allTime == 0L) {
            MessagePane(
                icon = Icons.Outlined.HourglassEmpty,
                title = stringResource(R.string.stats_empty),
                message = stringResource(R.string.stats_empty_hint),
                modifier = Modifier.padding(padding),
            )
            return@Scaffold
        }
        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(padding).fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item {
                Column(Modifier.widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Total(R.string.stats_today, s.totals.today, Modifier.weight(1f))
                        Total(R.string.stats_week, s.totals.week, Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Total(R.string.stats_month, s.totals.month, Modifier.weight(1f))
                        Total(R.string.stats_year, s.totals.year, Modifier.weight(1f))
                    }
                    Total(R.string.stats_all_time, s.totals.allTime, Modifier.fillMaxWidth())
                }
            }
            if (s.books.isNotEmpty()) {
                item {
                    Text(
                        stringResource(R.string.stats_books),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(top = 12.dp),
                    )
                }
                items(s.books, key = { it.bookId }) { BookTime(it) }
            }
        }
    }
}

@Composable
private fun Total(label: Int, millis: Long, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(readingTimeText(millis), style = MaterialTheme.typography.headlineSmall)
        }
    }
}

@Composable
private fun BookTime(item: BookReadingTime) {
    Row(
        Modifier.widthIn(max = 720.dp).fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BookCover(item.coverPath ?: item.coverUrl, item.title, Modifier.width(40.dp).height(60.dp))
        Column(Modifier.weight(1f)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (item.authors.isNotBlank()) {
                Text(
                    item.authors,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.removed) {
                Text(
                    stringResource(R.string.stats_removed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    maxLines = 1,
                )
            }
        }
        Text(readingTimeText(item.total), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

/** "< 1 min", "25 min", "3 h", "3 h 5 min". */
@Composable
fun readingTimeText(millis: Long): String {
    val minutes = millis / 60_000
    return when {
        millis == 0L -> stringResource(R.string.duration_none)
        minutes == 0L -> stringResource(R.string.duration_under_minute)
        minutes < 60 -> stringResource(R.string.duration_minutes, minutes.toInt())
        minutes % 60 == 0L -> stringResource(R.string.duration_hours_even, (minutes / 60).toInt())
        else -> stringResource(R.string.duration_hours, (minutes / 60).toInt(), (minutes % 60).toInt())
    }
}
