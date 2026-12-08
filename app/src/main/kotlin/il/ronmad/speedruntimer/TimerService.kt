package il.ronmad.speedruntimer

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.graphics.Outline
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Build
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.*
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.app.NotificationCompat
import androidx.core.view.updateLayoutParams
import androidx.preference.PreferenceManager
import com.afollestad.materialdialogs.MaterialDialog
import com.afollestad.materialdialogs.checkbox.checkBoxPrompt
import com.afollestad.materialdialogs.checkbox.isCheckPromptChecked
import il.ronmad.speedruntimer.activities.MainActivity
import il.ronmad.speedruntimer.data.Category
import il.ronmad.speedruntimer.data.Game
import il.ronmad.speedruntimer.data.GameRepository
import il.ronmad.speedruntimer.data.Split
import il.ronmad.speedruntimer.data.hasTime
import il.ronmad.speedruntimer.data.splitTimeOf
import il.ronmad.speedruntimer.databinding.TimerOverlayBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.pow

class TimerService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    lateinit var prefs: SharedPreferences
    private var chronometer: Chronometer? = null
    private var game: Game? = null
    private var category: Category? = null
    private var splits: List<Split> = emptyList()
    /** Index into [splits] of the split the run has reached, or -1 when no run is under way. */
    private var currentSplitIndex = -1
    private val segmentTimes: MutableList<Long> = mutableListOf()
    private var currentSplitStartTime = 0L
    private var attemptStartedAt: Long? = null
    private var hasSplits = false
    private var comparison: Comparison = Comparison.PERSONAL_BEST

    private lateinit var notificationManager: NotificationManager
    private lateinit var notificationBuilder: NotificationCompat.Builder
    private lateinit var receiver: BroadcastReceiver

    lateinit var mBinding: TimerOverlayBinding
    private lateinit var mWindowManager: WindowManager
    private lateinit var mWindowParams: WindowManager.LayoutParams
    private var moved = false
    private var timerX = 0
    private var timerY = 0

    private var startedProperly = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        IS_ACTIVE = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        IS_ACTIVE = true

        intent?.let {
            gameName = it.getStringExtra(getString(R.string.extra_game)).orEmpty()
            categoryName = it.getStringExtra(getString(R.string.extra_category)).orEmpty()
        }
        // A foreground service that hasn't posted its notification within a few seconds is killed
        // by the system, so it goes up before anything else — including the paths where the run
        // turns out to be unusable and the service stops again right away.
        startForeground(R.integer.notification_id, setupNotification())

        if (gameName.isEmpty() || categoryName.isEmpty()) {
            stopSelf()
            startedProperly = false
            return START_NOT_STICKY
        }

        serviceScope.launch { startTimer() }
        return super.onStartCommand(intent, flags, startId)
    }

    private suspend fun startTimer() {
        val loadedGame = GameRepository.getGameByName(gameName)
        val loadedCategory = GameRepository.getCategoryByName(gameName, categoryName)
        if (loadedGame == null || loadedCategory == null) {
            stopSelf()
            return
        }
        game = loadedGame
        category = loadedCategory
        timerX = loadedGame.timerX
        timerY = loadedGame.timerY
        splits = GameRepository.getSplits(loadedCategory.id)
        hasSplits = splits.isNotEmpty()

        setupReceiver()
        updateNotification()

        setupChronometerPrefs()

        mWindowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        setupLayoutComponents()
        setupView()

        startedProperly = true
        IS_ACTIVE = true
    }

    override fun onDestroy() {
        serviceScope.cancel()
        if (startedProperly) {
            mWindowManager.removeView(mBinding.root)
            unregisterReceiver(receiver)
        }
        if (::notificationManager.isInitialized) {
            notificationManager.cancel(R.integer.notification_close_confirmation_id)
        }
        IS_ACTIVE = false
        super.onDestroy()
    }

    /**
     * Closing a run in progress needs a confirmation, but a dialog opened from here can never sit
     * on top of the notification shade the user just tapped the button in, so the confirmation is
     * asked for in the shade itself. [fromOnResume] means the app is in front and the dialog does
     * show, which is the case when the timer has to be closed before using the app.
     */
    fun closeTimer(fromOnResume: Boolean) {
        if (chronometer?.started != true) {
            stopSelf()
        } else if (fromOnResume) {
            Dialogs.showTimerActiveDialog(this, true) { stopSelf() }
        } else {
            showCloseConfirmation()
        }
    }

    private fun showCloseConfirmation() {
        val notification = NotificationCompat.Builder(this, getString(R.string.notification_channel_id))
            .setSmallIcon(R.drawable.ic_timer_black_48dp)
            .setContentTitle(getString(R.string.close_timer_confirmation))
            .setContentText(getString(R.string.dialog_timer_active))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(
                R.drawable.ic_close_black_24dp,
                getString(R.string.close),
                broadcastPendingIntent(R.string.action_confirm_close_timer, 2)
            )
            .addAction(
                R.drawable.ic_close_black_24dp,
                getString(R.string.cancel),
                broadcastPendingIntent(R.string.action_cancel_close_timer, 3)
            )
            .build()
        notificationManager.notify(R.integer.notification_close_confirmation_id, notification)
    }

    private fun broadcastPendingIntent(action: Int, requestCode: Int) = PendingIntent.getBroadcast(
        this, requestCode,
        // Addressing our own package keeps the delivery working with the
        // RECEIVER_NOT_EXPORTED receiver registered by TimerService.
        Intent(getString(action)).setPackage(packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun updateNotification() {
        val bestTime = category?.bestTime ?: 0L
        notificationBuilder.setContentText(
            if (bestTime > 0) "PB: ${bestTime.getFormattedTime()}" else null
        )
        notificationManager.notify(R.integer.notification_id, notificationBuilder.build())
    }

    private fun setupChronometerPrefs() {
        prefs = PreferenceManager.getDefaultSharedPreferences(this)
        comparison = getComparison()
    }

    /**
     * The chronometer's appearance, read once so the instance owns it. The companion object
     * used to hold these; shared state that only works while a single timer exists.
     */
    private fun chronometerConfig() = ChronometerConfig(
        colorNeutral = prefs.getInt(
            getString(R.string.key_pref_color_neutral),
            getColorCpt(R.color.colorTimerNeutralDefault)
        ),
        colorAhead = prefs.getInt(
            getString(R.string.key_pref_color_ahead),
            getColorCpt(R.color.colorTimerAheadDefault)
        ),
        colorBehind = prefs.getInt(
            getString(R.string.key_pref_color_behind),
            getColorCpt(R.color.colorTimerBehindDefault)
        ),
        colorPB = prefs.getInt(
            getString(R.string.key_pref_color_pb),
            getColorCpt(R.color.colorTimerPBDefault)
        ),
        colorBestSegment = prefs.getInt(
            getString(R.string.key_pref_color_best_segment),
            getColorCpt(R.color.colorTimerBestSegmentDefault)
        ),
        countdown = prefs.getLong(getString(R.string.key_pref_timer_countdown), 0L),
        showMillis = prefs.getBoolean(getString(R.string.key_pref_timer_show_millis), true),
        alwaysMinutes = prefs.getBoolean(getString(R.string.key_pref_timer_always_minutes), true)
    )

    private fun setupReceiver() {
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    getString(R.string.action_close_timer) ->
                        closeTimer(intent.getBooleanExtra(getString(R.string.extra_close_timer_from_onresume), true))
                    getString(R.string.action_confirm_close_timer) -> stopSelf()
                    getString(R.string.action_cancel_close_timer) ->
                        notificationManager.cancel(R.integer.notification_close_confirmation_id)
                }
            }
        }
        val intentFilter = IntentFilter()
        intentFilter.addAction(getString(R.string.action_close_timer))
        intentFilter.addAction(getString(R.string.action_confirm_close_timer))
        intentFilter.addAction(getString(R.string.action_cancel_close_timer))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // RECEIVER_NOT_EXPORTED is a compile-time constant; the flag overload exists from API 26.
            @SuppressLint("InlinedApi")
            registerReceiver(receiver, intentFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(receiver, intentFilter)
        }
    }

    /** Built from the names the service was started with, so it can go up before anything is read from the database. */
    private fun setupNotification(): Notification {
        notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationBuilder = NotificationCompat.Builder(this, getString(R.string.notification_channel_id))
            .setSmallIcon(R.drawable.ic_timer_black_48dp)
            .setContentTitle("$gameName $categoryName")
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0,
                    Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .addAction(
                R.drawable.ic_close_black_24dp,
                getString(R.string.close_timer),
                PendingIntent.getBroadcast(
                    this, 0,
                    // Addressing our own package keeps the delivery working with the
                    // RECEIVER_NOT_EXPORTED receiver registered by TimerService.
                    Intent(getString(R.string.action_close_timer)).also {
                        it.setPackage(packageName)
                        it.putExtra(getString(R.string.extra_close_timer_from_onresume), false)
                    },
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setupNotificationChannel()
        }
        return notificationBuilder.build()
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun setupNotificationChannel() {
        val notificationChannel = NotificationChannel(
            getString(R.string.notification_channel_id),
            getString(R.string.app_name),
            NotificationManager.IMPORTANCE_LOW
        ).also {
            it.enableVibration(false)
            it.enableLights(false)
        }
        notificationManager.createNotificationChannel(notificationChannel)
    }

    @SuppressLint("ClickableViewAccessibility")
    @Suppress("DEPRECATION")
    private fun setupLayoutComponents() {
        setTheme(R.style.AppTheme)
        mBinding = TimerOverlayBinding.inflate(LayoutInflater.from(this))

        val config = chronometerConfig()
        chronometer = Chronometer(mBinding, config)

        setupDisplayPrefs(config.colorNeutral)

        setupOutline()
        mBinding.root.isLongClickable = true
        mBinding.root.setOnTouchListener(object : View.OnTouchListener {
            private var initialX: Int = 0
            private var initialY: Int = 0
            private var initialTouchX: Float = 0f
            private var initialTouchY: Float = 0f

            var touchTime: Long = 0
            var prevTapTime: Long = 0

            /**
             * The tap that launched the timer can still be under the user's finger when the
             * overlay appears, so the first touch is dropped when it lands within this window
             * of the overlay being shown. Once that first touch has been seen the guard is
             * spent: measuring every touch against a timestamp taken when the listener was
             * created — which is what this used to do — gated nothing at all, since the
             * overlay always outlived the window long before the first real touch.
             */
            private val shownAt = System.currentTimeMillis()
            private var startupGuardSpent = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        if (!startupGuardSpent) {
                            startupGuardSpent = true
                            if (System.currentTimeMillis() - shownAt <= STARTUP_GUARD_MS) {
                                return false
                            }
                        }
                        initialX = mWindowParams.x
                        initialY = mWindowParams.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        touchTime = System.currentTimeMillis()
                        moved = false
                    }
                    MotionEvent.ACTION_UP -> {
                        if (moved)
                            saveTimerPosition()
                        if (moved || System.currentTimeMillis() - touchTime >= 250) return false
                        // Prevent accidental double-clicking
                        val currentTime = System.currentTimeMillis()
                        if (currentTime - prevTapTime < 400) return false
                        prevTapTime = currentTime

                        val splitTime = chronometer?.timeElapsed ?: 0L
                        if (chronometer?.running == true) {
                            if (splitTime < 0) return false
                            if (hasSplits) {
                                // Split, or stop if on final split.
                                val segmentTime = splitTime - currentSplitStartTime
                                segmentTimes.add(segmentTime)
                                if (prefs.getBoolean(getString(R.string.key_pref_timer_show_delta), true)) {
                                    getCurrentSplit()?.let { updateDelta(it, splitTime) }
                                }

                                // Split, or stop when the split just reached was the last one.
                                val nextIndex = nextSplitIndex(currentSplitIndex, splits.lastIndex)
                                if (nextIndex != null) {
                                    currentSplitIndex = nextIndex
                                    showSplit(nextIndex)
                                } else {
                                    timerStop()
                                }
                            } else {
                                // No splits, so just stop.
                                timerStop()
                            }
                        } else {
                            if (currentSplitIndex < 0)
                                timerStart()
                        }
                        currentSplitStartTime = splitTime.coerceAtLeast(0L)
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val displaySize = displaySize()
                        val targetX = (initialX + (event.rawX - initialTouchX).toInt())
                            .coerceIn(0, displaySize.x - v.width)
                        val targetY = (initialY + (event.rawY - initialTouchY).toInt())
                            .coerceIn(0, displaySize.y - v.height)
                        if (moved || (targetX - initialX).toDouble().pow(2.0) + (targetY - initialY).toDouble()
                                .pow(2.0) >= 30 * 30
                        ) {
                            moved = true
                            mWindowParams.x = targetX
                            mWindowParams.y = targetY
                            mWindowManager.updateViewLayout(mBinding.root, mWindowParams)
                        }
                    }
                }
                v.performClick()
                return false
            }
        })

        mBinding.root.setOnLongClickListener {
            val time = chronometer?.timeElapsed ?: 0L
            val updateData = prefs.getBoolean(getString(R.string.key_pref_save_time_data), true)
            val bestTime = category?.bestTime ?: 0L
            when {
                moved -> return@setOnLongClickListener false
                time <= 0 -> timerReset(updateData = false)
                chronometer?.running == true || (bestTime > 0 && bestTime in 0..time) ->
                    timerReset(updateData = updateData)
                bestTime == 0L -> timerReset(time, updateData = updateData)
                !updateData -> timerReset(updateData = false)
                else -> {
                    MaterialDialog(this).show {
                        title(text = "New personal best!")
                        val format = "%-16s%s"
                        message(
                            text = format.format("Previous PB:", bestTime.getFormattedTime()) +
                                    "\n" + format.format("Improvement:", (time - bestTime).getFormattedTime())
                        )
                        checkBoxPrompt(text = if (hasSplits) "Save splits" else "Save", isCheckedDefault = true) {}
                        positiveButton(R.string.reset) {
                            timerReset(time, updateData = isCheckPromptChecked())
                        }
                        negativeButton(R.string.cancel)
                        window?.setType(
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                            else
                                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
                        )
                    }
                }
            }
            true
        }
    }

    private fun setupDisplayPrefs(colorNeutral: Int) {
        setupBackground()

        val typeface = setupFont()
        setupSize(typeface)

        mBinding.currentSplit.setTextColor(colorNeutral)
    }

    /**
     * A chosen game background replaces the solid colour preference, and is washed with a light
     * scrim so the configured digit colours stay readable over an arbitrary photo. The frame for
     * the current split's picture only ever holds a picture of its own, so the timer is never
     * left showing an empty one.
     */
    private fun setupBackground() {
        mBinding.root.background = roundedDrawable(
            prefs.getInt(
                getString(R.string.key_pref_color_background),
                getColorCpt(R.color.colorTimerBackgroundDefault)
            )
        )
    }

    private fun roundedDrawable(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = resources.getDimension(R.dimen.timer_corner_radius)
        setColor(color)
    }

    /**
     * The overlay is drawn round, whatever background it ends up with. A chosen game photo is a
     * plain bitmap layer, which carries no rounded outline of its own, so the shape is set here
     * once and [android.view.View.setClipToOutline] rounds every background with it.
     */
    private fun setupOutline() {
        val cornerRadius = resources.getDimension(R.dimen.timer_corner_radius)
        mBinding.root.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerRadius)
            }
        }
        mBinding.root.clipToOutline = true
    }

    /** Runs once the overlay has been measured, so the image is decoded at the size it's shown. */
    private fun applyBackgroundImage() {
        val path = game?.imagePath ?: return
        val maxSize = 2 * maxOf(mBinding.root.width, mBinding.root.height)
        val bitmap = Images.load(path, maxSize) ?: return
        mBinding.root.background = LayerDrawable(
            arrayOf(
                BitmapDrawable(resources, bitmap),
                ColorDrawable(
                    prefs.getInt(
                        getString(R.string.key_pref_color_scrim),
                        getColorCpt(R.color.colorTimerScrimDefault)
                    )
                )
            )
        )
    }

    private fun setupSize(typeface: Typeface) {
        val timerSizesVals = resources.getStringArray(R.array.timer_sizes_values)
        val size = prefs.getString(getString(R.string.key_pref_timer_size), timerSizesVals[1])!!
            .toFloat() * COMPACT_SCALE
        val millisSize = size * 0.75f
        val deltaSize = size * 0.45f
        val splitSize = size * 0.55f
        val glyphWidth = TimerFonts.glyphWidthPx(typeface, size, resources.displayMetrics)
        mBinding.apply {
            chronoViewSet.forEach {
                it.textSize = size
                // The glyphs sit side by side, one view each, so a font whose digits aren't all
                // the same width would shift the whole clock sideways on every change of digit.
                it.gravity = Gravity.CENTER_HORIZONTAL
                it.updateLayoutParams<ConstraintLayout.LayoutParams> { width = glyphWidth }
            }
            chronoDot.textSize = millisSize
            chronoMilli2.textSize = millisSize
            chronoMilli1.textSize = millisSize
            delta.textSize = deltaSize
            currentSplit.textSize = splitSize
        }
    }

    private fun setupFont(): Typeface {
        val typeface = TimerFonts.typeface(this)
        mBinding.chronoViewSet.forEach { it.typeface = typeface }
        return typeface
    }

    @Suppress("DEPRECATION")
    private fun setupView() {
        mWindowParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        mWindowParams.gravity = Gravity.TOP or Gravity.START

        mWindowManager.addView(mBinding.root, mWindowParams)
        // The view has no size until the first layout pass, so the background is only decoded and
        // the saved position pulled back on screen once it has been measured.
        mBinding.root.post {
            applyBackgroundImage()
            resetTimerPosition()
        }
    }

    @Suppress("DEPRECATION")
    private fun displaySize(): Point {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = mWindowManager.currentWindowMetrics.bounds
            return Point(bounds.width(), bounds.height())
        }
        val metrics = DisplayMetrics()
        mWindowManager.defaultDisplay.getMetrics(metrics)
        return Point(metrics.widthPixels, metrics.heightPixels)
    }

    private fun resetTimerPosition() {
        val displaySize = displaySize()
        // The window is laid out with WRAP_CONTENT, so mWindowParams.width carries no real
        // measurement to clamp against; the added view's size does.
        val width = mBinding.root.width.coerceAtLeast(0)
        val height = mBinding.root.height.coerceAtLeast(0)
        mWindowParams.x = timerX.coerceIn(0, (displaySize.x - width).coerceAtLeast(0))
        mWindowParams.y = timerY.coerceIn(0, (displaySize.y - height).coerceAtLeast(0))
        mWindowManager.updateViewLayout(mBinding.root, mWindowParams)
    }

    private fun saveTimerPosition() {
        timerX = mWindowParams.x
        timerY = mWindowParams.y
        val gameId = game?.id ?: return
        serviceScope.launch {
            GameRepository.setTimerPosition(gameId, timerX, timerY)
        }
    }

    private fun timerReset(newPB: Long = 0L, updateData: Boolean = true) {
        chronometer?.reset()
        val startedAt = attemptStartedAt
        attemptStartedAt = null
        if (updateData) {
            val runSegments = segmentTimes.toList()
            serviceScope.launch { saveRun(runSegments, newPB, startedAt) }
        }
        resetSplits()
        resetTimerPosition()
    }

    private suspend fun saveRun(runSegments: List<Long>, newPB: Long, startedAt: Long?) {
        val currentCategory = category ?: return
        val endedAt = System.currentTimeMillis()
        if (newPB == 0L) {
            GameRepository.applyRunToSplits(currentCategory.id, runSegments, false)
        } else {
            // Only the best time is written here: recordAttempt below is what bumps the run count,
            // and bumping it again here would inflate it by one on every personal best.
            GameRepository.setCategoryBestTime(currentCategory.id, newPB)
            GameRepository.applyRunToSplits(currentCategory.id, runSegments, true)
        }
        // Recorded after the times are folded in, since this is what bumps the run count.
        GameRepository.recordAttempt(
            currentCategory.id,
            startedAt = startedAt,
            endedAt = endedAt,
            time = newPB.takeIf { it > 0L } ?: runSegments.sum()
        )
        category = GameRepository.getCategoryById(currentCategory.id)
        splits = GameRepository.getSplits(currentCategory.id)
        updateNotification()
    }

    private fun resetSplits() {
        segmentTimes.clear()
        currentSplitIndex = -1
        mBinding.delta.visibility = View.GONE
        mBinding.currentSplit.visibility = View.GONE
        hideSplitImage()
    }

    private fun hideSplitImage() {
        mBinding.splitImage.setImageDrawable(null)
        mBinding.splitImage.visibility = View.GONE
    }

    /** Shows the split at [index] and paints the timer against its comparison time. */
    private fun showSplit(index: Int) {
        val split = splits.getOrNull(index) ?: return
        chronometer?.compareAgainst =
            if (split.hasTime(comparison)) splits.splitTimeOf(split, comparison) else 0L
        mBinding.currentSplit.text = split.name
        showSplitImage(split)
    }

    private fun showSplitImage(split: Split) {
        val path = split.imagePath
        val bitmap = if (path.isNullOrBlank()) null else {
            // The overlay is a window of its own, with no view tree lifecycle owner to hand the
            // decode to. It is small enough to do inline: Images.load downsamples to the frame size
            // and caches, so this is a cache hit on every split after the first.
            val maxSize = resources.getDimensionPixelSize(R.dimen.timer_split_image_size)
            Images.load(path, maxSize)
        }
        mBinding.splitImage.setImageBitmap(bitmap)
        // An invisible frame keeps the space it needs, so the timer doesn't resize between one
        // split and the next, without ever showing the empty placeholder behind a split.
        mBinding.splitImage.visibility = when {
            bitmap != null -> View.VISIBLE
            splits.any { !it.imagePath.isNullOrBlank() } -> View.INVISIBLE
            else -> View.GONE
        }
    }

    private fun timerStart() {
        attemptStartedAt = System.currentTimeMillis()
        if (hasSplits) {
            currentSplitIndex = 0
            showSplit(0)
            mBinding.currentSplit.visibility =
                if (prefs.getBoolean(getString(R.string.key_pref_timer_show_current_split), true))
                    View.VISIBLE
                else View.GONE
        } else {
            chronometer?.compareAgainst = category?.bestTime ?: 0L
        }
        chronometer?.start()
        Toast.makeText(this, R.string.toast_timer_controls, Toast.LENGTH_LONG).show()
    }

    private fun timerStop() {
        chronometer?.stop()
        mBinding.currentSplit.visibility = View.GONE
        hideSplitImage()
    }

    /** The split the run has just reached, which is the one the delta is drawn against. */
    private fun getCurrentSplit(): Split? = splits.getOrNull(currentSplitIndex)

    private fun updateDelta(currentSplit: Split, splitTime: Long) {
        val segmentTime = splitTime - currentSplitStartTime
        val delta = splitTime - splits.splitTimeOf(currentSplit, comparison)
        mBinding.delta.text = delta.getFormattedTime(plusSign = true)
        chronometer?.let { chrono ->
            mBinding.delta.setTextColor(
                when {
                    segmentTime < currentSplit.bestTime -> chrono.colorBestSegment
                    delta < 0 -> chrono.colorAhead
                    else -> chrono.colorBehind
                }
            )
        }
        mBinding.delta.visibility = if (!currentSplit.hasTime(comparison)) View.GONE else View.VISIBLE
    }

    companion object {

        /** The chosen timer size stays relative, but the whole overlay renders a fifth smaller. */
        private const val COMPACT_SCALE = 0.8f

        /** How long after the overlay appears a touch is treated as the one that launched it. */
        private const val STARTUP_GUARD_MS = 300L

        var IS_ACTIVE = false
        var gameName = ""
        var categoryName = ""

        private val scope = CoroutineScope(Dispatchers.Main)

        fun launchTimer(
            context: Context?,
            gameName: String,
            categoryName: String
        ) = scope.launch {
            context ?: return@launch
            if (IS_ACTIVE) {
                context.showToast(context.getString(R.string.toast_close_active_timer))
                return@launch
            }
            context.startTimerService(gameName, categoryName)
        }
    }
}

/**
 * Where the split walk goes once the split at [current] is reached, or null when the run is
 * over. Pure so the walk's rules can be tested off-device; the walk itself used to lean on a
 * list iterator being navigated backwards and forwards, which only worked by luck.
 */
internal fun nextSplitIndex(current: Int, lastIndex: Int): Int? =
    if (current < lastIndex) current + 1 else null