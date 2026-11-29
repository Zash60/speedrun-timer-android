package il.ronmad.speedruntimer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.widget.ImageView
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream

/**
 * Storage and decoding for the pictures the user picks for a game's timer background and for
 * each split.
 *
 * Picked images are copied into the app's private storage instead of being referenced by their
 * picker URI. The read permission a picker grants is temporary, and the timer service has to be
 * able to load the same file much later, on top of whichever app is being run.
 */
object Images {

    private const val DIRECTORY = "images"
    private const val EXTENSION = "img"
    private const val QUALITY = 85

    /** Longest edge kept when saving a game background, which is shown behind the whole splits screen. */
    const val GAME_MAX_DIMENSION = 1440

    /** Longest edge kept for a split picture, which is only ever shown as a small thumbnail. */
    const val SPLIT_MAX_DIMENSION = 720

    private val cache = object : LruCache<String, Bitmap>(cacheSizeBytes()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun gameFileName(gameId: Long) = "game_$gameId"

    fun splitFileName(splitId: Long) = "split_$splitId"

    private fun cacheSizeBytes(): Int =
        ((Runtime.getRuntime().maxMemory() / 1024).toInt() / 8) * 1024

    private fun fileFor(context: Context, fileName: String): File {
        val directory = File(context.filesDir, DIRECTORY)
        if (!directory.exists()) directory.mkdirs()
        return File(directory, "$fileName.$EXTENSION")
    }

    /**
     * Copies the picked [uri] into [fileName], downscaling it so a modern camera photo doesn't
     * turn into a multi-megabyte file. Returns the stored path, or null if the image could not
     * be read or written.
     */
    suspend fun store(
        context: Context,
        uri: Uri,
        fileName: String,
        maxDimension: Int = GAME_MAX_DIMENSION
    ): String? = withContext(Dispatchers.IO) {
        val bitmap = decode({ context.contentResolver.openInputStream(uri) }, maxDimension)
            ?: return@withContext null
        val target = fileFor(context, fileName)
        try {
            FileOutputStream(target).use { out -> bitmap.compress(compressFormat(), QUALITY, out) }
            cache.put(target.absolutePath, bitmap)
            target.absolutePath
        } catch (e: Exception) {
            target.delete()
            cache.remove(target.absolutePath)
            null
        }
    }

    /** Deletes a stored image and drops it from the cache. */
    fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        cache.remove(path)
        File(path).delete()
    }

    fun deleteAll(paths: Collection<String>) {
        paths.forEach { delete(it) }
    }

    /**
     * Decodes [path] so that its longest edge is at most [maxDimension], which keeps a full-size
     * picture from being decoded into memory only to fill a thumbnail. Returns a cached bitmap
     * when one is already around.
     */
    fun load(path: String?, maxDimension: Int): Bitmap? {
        if (path.isNullOrBlank()) return null
        cache.get(path)?.let { return it }
        if (!File(path).exists()) return null
        val bitmap = decode({ FileInputStream(path) }, maxDimension) ?: return null
        cache.put(path, bitmap)
        return bitmap
    }

    /**
     * Loads [path] into [imageView] off the main thread. The view's tag guards against the holder
     * being recycled onto a different split while the decode is still running.
     */
    fun loadInto(imageView: ImageView, path: String, maxDimension: Int) {
        val cached = cache.get(path)
        if (cached != null) {
            imageView.setImageBitmap(cached)
            return
        }
        imageView.setImageDrawable(null)
        val scope = imageView.findViewTreeLifecycleOwner()?.lifecycleScope ?: return
        scope.launch {
            val bitmap = withContext(Dispatchers.IO) { load(path, maxDimension) }
            if (bitmap != null && imageView.tag == path) {
                imageView.setImageBitmap(bitmap)
            }
        }
    }

    private fun decode(openStream: () -> InputStream?, maxDimension: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSizeFor(bounds.outWidth, bounds.outHeight, maxDimension)
        }
        openStream()?.use { BitmapFactory.decodeStream(it, null, options) }
    } catch (e: Exception) {
        null
    }

    /** Largest power of two that keeps both edges at or above [maxDimension]. */
    private fun sampleSizeFor(width: Int, height: Int, maxDimension: Int): Int {
        if (width <= 0 || height <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= maxDimension && height / (sample * 2) >= maxDimension) {
            sample *= 2
        }
        return sample
    }

    @Suppress("DEPRECATION")
    private fun compressFormat(): Bitmap.CompressFormat =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
        else Bitmap.CompressFormat.WEBP
}
