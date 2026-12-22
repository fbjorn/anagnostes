package cc.fbjorn.anagnostes.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.View
import android.widget.RemoteViews
import cc.fbjorn.anagnostes.AnagnostesApp
import cc.fbjorn.anagnostes.MainActivity
import cc.fbjorn.anagnostes.R
import cc.fbjorn.anagnostes.data.db.BookDao
import cc.fbjorn.anagnostes.data.db.LastBook
import cc.fbjorn.anagnostes.reader.ReaderActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Home-screen widget: the cover of the last opened book; tapping it opens the book in the reader. */
class LastBookWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val container = (context.applicationContext as AnagnostesApp).container
        val pending = goAsync()
        container.appScope.launch {
            try {
                render(context, container.database.books().lastBook())
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        /** Keeps every placed widget in step with the library, for as long as the process lives. */
        fun observe(context: Context, books: BookDao, scope: CoroutineScope) {
            val app = context.applicationContext
            scope.launch {
                books.observeLastBook().distinctUntilChanged().collect { render(app, it) }
            }
        }

        private suspend fun render(context: Context, book: LastBook?) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LastBookWidget::class.java))
            if (ids.isEmpty()) return
            val cover = book?.coverPath?.let { withContext(Dispatchers.IO) { decodeCover(it) } }
            manager.updateAppWidget(ids, views(context, book, cover))
        }

        private fun views(context: Context, book: LastBook?, cover: Bitmap?): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_last_book)
            if (cover != null) {
                views.setImageViewBitmap(R.id.widget_cover, cover)
                views.setContentDescription(R.id.widget_cover, book?.title)
                views.setViewVisibility(R.id.widget_cover, View.VISIBLE)
                views.setViewVisibility(R.id.widget_placeholder, View.GONE)
            } else {
                // No cover (or no book yet): the title on a plain card.
                views.setViewVisibility(R.id.widget_cover, View.GONE)
                views.setViewVisibility(R.id.widget_placeholder, View.VISIBLE)
                views.setTextViewText(R.id.widget_title, book?.title ?: context.getString(R.string.widget_no_book))
                views.setTextViewText(R.id.widget_authors, book?.authors.orEmpty())
                views.setViewVisibility(R.id.widget_authors, if (book?.authors.isNullOrBlank()) View.GONE else View.VISIBLE)
            }
            // The book opens over the app, as from the shelf, so there is a shelf to go back to.
            // With an action of its own: Android ignores an intent equal to the one that started the task,
            // which older versions of the widget did with the reader's.
            val intents = listOfNotNull(
                MainActivity.launchIntent(context),
                book?.let { ReaderActivity.intent(context, it.id).setAction(Intent.ACTION_VIEW) },
            )
            views.setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivities(
                    context,
                    0,
                    intents.toTypedArray(),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            return views
        }

        /** Widgets get their bitmaps over IPC, so keep them small. */
        private fun decodeCover(path: String): Bitmap? {
            val file = File(path).takeIf { it.exists() } ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            while (bounds.outHeight / (sample * 2) >= MAX_COVER_HEIGHT) sample *= 2
            return BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        }

        private const val MAX_COVER_HEIGHT = 600
    }
}
