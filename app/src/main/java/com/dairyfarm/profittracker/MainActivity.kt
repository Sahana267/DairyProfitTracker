package com.dairyfarm.profittracker

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

data class Cattle(
    val id: Long,
    val tag: String,
    val name: String,
    val age: Double,
    val breed: String,
    val status: String,
    val createdAt: Long
)

data class MilkEntry(
    val id: Long,
    val cattleId: Long,
    val date: String,
    val morning: Double,
    val evening: Double
) {
    val total: Double get() = morning + evening
}

data class HealthEntry(
    val id: Long,
    val cattleId: Long,
    val vaccine: String,
    val doneAt: Long,
    val dueAt: Long,
    val notes: String
)

class MainActivity : Activity() {
    private lateinit var db: DairyDb
    private lateinit var prefs: SharedPreferences
    private lateinit var root: FrameLayout
    private var currentTab = Tab.HOME

    private val green = Color.rgb(31, 122, 77)
    private val ink = Color.rgb(23, 33, 28)
    private val surface = Color.rgb(247, 250, 245)
    private val line = Color.rgb(216, 226, 218)
    private val warning = Color.rgb(179, 97, 0)
    private val danger = Color.rgb(184, 47, 47)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = DairyDb(this)
        prefs = getSharedPreferences("dairy_session", MODE_PRIVATE)
        root = FrameLayout(this)
        setContentView(root)

        if (prefs.getString("current_user", null).isNullOrBlank()) {
            showLogin()
        } else {
            showApp(Tab.HOME)
        }
    }

    private fun showLogin() {
        root.removeAllViews()
        val scroll = ScrollView(this).apply { setBackgroundColor(surface) }
        val box = LinearLayout(this).vertical().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(42), dp(24), dp(24))
        }
        scroll.addView(box, matchWrap())

        box.addView(title(getString(R.string.app_name), 30))
        box.addView(text(getString(R.string.app_description), 16, Color.DKGRAY).withTop(8))

        val user = input(getString(R.string.username_hint))
        val pass = input(getString(R.string.password_hint)).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        box.addView(user.withTop(34))
        box.addView(pass.withTop(12))

        val login = primaryButton(getString(R.string.login_btn))
        val signup = secondaryButton(getString(R.string.signup_btn))
        box.addView(login.withTop(22))
        box.addView(signup.withTop(10))
        box.addView(text(getString(R.string.login_disclaimer), 13, Color.GRAY).withTop(18))

        login.setOnClickListener {
            val username = user.text.toString().trim()
            val password = pass.text.toString()
            when {
                username.isBlank() || password.isBlank() -> toast(getString(R.string.err_fill_fields))
                !db.userExists(username) -> toast(getString(R.string.err_no_account))
                db.validateUser(username, password) -> {
                    prefs.edit().putString("current_user", username).putLong("last_login", System.currentTimeMillis()).apply()
                    showApp(Tab.HOME)
                }
                else -> toast(getString(R.string.err_wrong_credentials))
            }
        }
        signup.setOnClickListener {
            val username = user.text.toString().trim()
            val password = pass.text.toString()
            when {
                username.length < 3 -> toast(getString(R.string.err_username_short))
                password.length < 8 -> toast(getString(R.string.err_password_short))
                db.userExists(username) -> toast(getString(R.string.err_account_exists))
                else -> {
                    db.createUser(username, password)
                    prefs.edit().putString("current_user", username).putLong("last_login", System.currentTimeMillis()).apply()
                    seedFirstRun()
                    showApp(Tab.HOME)
                }
            }
        }

        root.addView(scroll)
    }

    private fun seedFirstRun() {
        if (db.cattleCount() > 0) return
        val first = db.addCattle("TAG-001", "Lakshmi", 3.5, "Gir", "Healthy")
        val second = db.addCattle("TAG-002", "Ganga", 4.0, "Jersey", "Needs attention")
        val today = today()
        db.addMilk(first, today, 8.5, 7.0)
        db.addMilk(second, today, 6.0, 5.5)
        db.addHealth(first, "FMD", System.currentTimeMillis() - days(160), System.currentTimeMillis() + days(5), "Booster due soon")
        db.addHealth(second, "HS", System.currentTimeMillis() - days(210), System.currentTimeMillis() - days(2), "Call veterinarian")
    }

    private fun showApp(tab: Tab) {
        currentTab = tab
        root.removeAllViews()
        val page = LinearLayout(this).vertical().apply { setBackgroundColor(surface) }
        val content = FrameLayout(this)
        val nav = navBar()
        page.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        page.addView(nav, LinearLayout.LayoutParams(-1, dp(72)))
        root.addView(page)

        val view = when (tab) {
            Tab.HOME -> homeView()
            Tab.CATTLE -> cattleView()
            Tab.MILK -> milkView()
            Tab.HEALTH -> healthView()
            Tab.ANALYTICS -> analyticsView()
            Tab.SETTINGS -> settingsView()
        }
        content.addView(view)
    }

    private fun homeView(): View {
        val scroll = pageScroll()
        val box = pageBox()
        scroll.addView(box)
        val name = prefs.getString("current_user", getString(R.string.farmer)).orEmpty()
        box.addView(title(getString(R.string.welcome_user, name.replaceFirstChar { it.uppercase() }), 26))

        val cattle = db.getCattle()
        val alerts = db.getDueHealth()
        val totalMilk = db.getMilkForDate(today()).sumOf { it.total }

        box.addView(statsRow(listOf(getString(R.string.label_cattle) to cattle.size.toString(), getString(R.string.label_today_milk) to getString(R.string.format_liters, format(totalMilk)))).withTop(18))
        if (alerts.isEmpty()) {
            box.addView(card(getString(R.string.no_urgent_alerts), getString(R.string.clear_schedule), green).withTop(14))
        } else {
            val alert = alerts.first()
            val cow = cattle.firstOrNull { it.id == alert.cattleId }
            box.addView(card(getString(R.string.vaccination_alert), getString(R.string.vaccination_due_msg, cow?.tag ?: getString(R.string.cow), alert.vaccine, date(alert.dueAt)), danger).withTop(14))
        }

        box.addView(section(getString(R.string.herd_overview)).withTop(22))
        cattle.forEach { cow ->
            val latest = db.latestMilk(cow.id)
            box.addView(cowCard(cow, latest).withTop(10))
        }
        box.addView(primaryButton(getString(R.string.add_cow)).apply { setOnClickListener { showCattleDialog(null) } }.withTop(18))
        return scroll
    }

    private fun cattleView(): View {
        val scroll = pageScroll()
        val box = pageBox()
        scroll.addView(box)
        box.addView(title("Cattle Register", 26))
        box.addView(primaryButton("Add new cow").apply { setOnClickListener { showCattleDialog(null) } }.withTop(16))
        db.getCattle().forEach { cow ->
            box.addView(cowCard(cow, db.latestMilk(cow.id)).apply {
                setOnClickListener { showCattleDialog(cow) }
            }.withTop(10))
        }
        return scroll
    }

    private fun milkView(): View {
        val scroll = pageScroll()
        val box = pageBox()
        scroll.addView(box)
        box.addView(title("Milk Diary", 26))
        box.addView(primaryButton("Log milk yield").apply { setOnClickListener { showMilkDialog() } }.withTop(16))
        val grouped = db.getMilk().groupBy { it.date }.toSortedMap(compareByDescending { it })
        grouped.forEach { (day, entries) ->
            val total = entries.sumOf { it.total }
            box.addView(section("$day - ${format(total)} L").withTop(18))
            entries.forEach { entry ->
                val cow = db.getCattle(entry.cattleId)
                box.addView(card(cow?.tag ?: "Cow", "Morning ${format(entry.morning)} L, evening ${format(entry.evening)} L, total ${format(entry.total)} L", green).withTop(8))
            }
        }
        return scroll
    }

    private fun healthView(): View {
        val scroll = pageScroll()
        val box = pageBox()
        scroll.addView(box)
        box.addView(title("Health & Vaccines", 26))
        box.addView(primaryButton("Record vaccination").apply { setOnClickListener { showHealthDialog() } }.withTop(16))
        val records = db.getHealth()
        if (records.isEmpty()) {
            box.addView(card("No health records", "Add vaccination and treatment schedules here.", green).withTop(14))
        }
        records.sortedBy { it.dueAt }.forEach { h ->
            val cow = db.getCattle(h.cattleId)
            val overdue = h.dueAt < System.currentTimeMillis()
            val color = if (overdue) danger else if (h.dueAt < System.currentTimeMillis() + days(7)) warning else green
            box.addView(card("${cow?.tag ?: "Cow"} - ${h.vaccine}", "Done ${date(h.doneAt)}. Next due ${date(h.dueAt)}. ${h.notes}", color).withTop(10))
        }
        return scroll
    }

    private fun analyticsView(): View {
        val scroll = pageScroll()
        val box = pageBox()
        scroll.addView(box)
        box.addView(title("Milk Analytics", 26))
        val entries = db.getMilk().sortedBy { it.date }
        val total = entries.sumOf { it.total }
        val average = if (entries.isEmpty()) 0.0 else total / entries.size
        val best = entries.maxByOrNull { it.total }
        box.addView(statsRow(listOf("Average" to "${format(average)} L", "Total" to "${format(total)} L")).withTop(18))
        box.addView(card("Best day", best?.let { "${it.date}: ${format(it.total)} L" } ?: "No milk entries yet", green).withTop(14))
        box.addView(AnalyticsChartView(this, entries).withTop(18))
        return scroll
    }

    private fun settingsView(): View {
        val scroll = pageScroll()
        val box = pageBox()
        scroll.addView(box)
        box.addView(title("Settings", 26))
        box.addView(card("Offline database", "Cattle, milk, and health records are stored locally on this Android device.", green).withTop(18))
        box.addView(card("Backup note", "Use Android device backup or export the database from app data for farm record keeping.", green).withTop(10))
        box.addView(secondaryButton("Log out").apply {
            setOnClickListener {
                prefs.edit().clear().apply()
                showLogin()
            }
        }.withTop(18))
        return scroll
    }

    private fun navBar(): LinearLayout {
        val nav = LinearLayout(this).horizontal().apply {
            setPadding(dp(4), dp(6), dp(4), dp(8))
            setBackgroundColor(Color.WHITE)
        }
        Tab.entries.forEach { tab ->
            val b = Button(this).apply {
                text = tab.label
                textSize = 11f
                setTextColor(if (tab == currentTab) Color.WHITE else ink)
                setBackgroundColor(if (tab == currentTab) green else Color.TRANSPARENT)
                setOnClickListener { showApp(tab) }
            }
            nav.addView(b, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return nav
    }

    private fun cowCard(cow: Cattle, latest: MilkEntry?): View {
        val subtitle = buildString {
            append("${cow.name} - ${cow.breed}, ${format(cow.age)} years")
            append("\nStatus: ${cow.status}")
            append("\nLast milk: ${latest?.let { "${format(it.total)} L on ${it.date}" } ?: "No entry"}")
        }
        val color = if (cow.status.contains("attention", true)) warning else green
        return card(cow.tag, subtitle, color)
    }

    private fun showCattleDialog(cattle: Cattle?) {
        val form = LinearLayout(this).vertical().pad(18)
        val tag = input("Ear tag ID").apply { setText(cattle?.tag.orEmpty()) }
        val name = input("Name").apply { setText(cattle?.name.orEmpty()) }
        val age = input("Age in years").apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(cattle?.age?.let { format(it) }.orEmpty())
        }
        val breed = input("Breed").apply { setText(cattle?.breed.orEmpty()) }
        val status = Spinner(this)
        val choices = listOf("Healthy", "Needs attention", "Sold")
        status.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, choices)
        status.setSelection(max(0, choices.indexOf(cattle?.status ?: "Healthy")))
        form.addView(tag.withTop(6))
        form.addView(name.withTop(8))
        form.addView(age.withTop(8))
        form.addView(breed.withTop(8))
        form.addView(status.withTop(8))

        AlertDialog.Builder(this)
            .setTitle(if (cattle == null) "Add cow" else "Edit cow")
            .setView(form)
            .setPositiveButton("Save") { _, _ ->
                val parsedAge = age.text.toString().toDoubleOrNull() ?: 0.0
                if (tag.text.isBlank() || name.text.isBlank() || breed.text.isBlank() || parsedAge <= 0.0) {
                    toast("Enter valid cow details")
                    return@setPositiveButton
                }
                if (cattle == null) {
                    db.addCattle(tag.text.toString().trim(), name.text.toString().trim(), parsedAge, breed.text.toString().trim(), choices[status.selectedItemPosition])
                } else {
                    db.updateCattle(cattle.id, tag.text.toString().trim(), name.text.toString().trim(), parsedAge, breed.text.toString().trim(), choices[status.selectedItemPosition])
                }
                showApp(currentTab)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMilkDialog() {
        val cattle = db.getCattle()
        if (cattle.isEmpty()) {
            toast("Add cattle first")
            return
        }
        val form = LinearLayout(this).vertical().pad(18)
        val cowSpinner = Spinner(this)
        cowSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, cattle.map { "${it.tag} - ${it.name}" })
        val date = input("Date yyyy-MM-dd").apply { setText(today()) }
        val morning = input("Morning liters").apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL }
        val evening = input("Evening liters").apply { inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL }
        form.addView(cowSpinner.withTop(6))
        form.addView(date.withTop(8))
        form.addView(morning.withTop(8))
        form.addView(evening.withTop(8))

        AlertDialog.Builder(this)
            .setTitle("Log milk yield")
            .setView(form)
            .setPositiveButton("Save") { _, _ ->
                val m = morning.text.toString().toDoubleOrNull() ?: -1.0
                val e = evening.text.toString().toDoubleOrNull() ?: -1.0
                if (m < 0.0 || e < 0.0 || date.text.isBlank()) {
                    toast("Enter valid milk details")
                    return@setPositiveButton
                }
                db.addMilk(cattle[cowSpinner.selectedItemPosition].id, date.text.toString().trim(), m, e)
                showApp(Tab.MILK)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showHealthDialog() {
        val cattle = db.getCattle()
        if (cattle.isEmpty()) {
            toast("Add cattle first")
            return
        }
        val form = LinearLayout(this).vertical().pad(18)
        val cowSpinner = Spinner(this)
        cowSpinner.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, cattle.map { "${it.tag} - ${it.name}" })
        val vaccine = input("Vaccine or treatment")
        val dueDays = input("Next due in days").apply { inputType = InputType.TYPE_CLASS_NUMBER }
        val notes = input("Notes")
        form.addView(cowSpinner.withTop(6))
        form.addView(vaccine.withTop(8))
        form.addView(dueDays.withTop(8))
        form.addView(notes.withTop(8))

        AlertDialog.Builder(this)
            .setTitle("Record vaccination")
            .setView(form)
            .setPositiveButton("Save") { _, _ ->
                val daysAhead = dueDays.text.toString().toLongOrNull() ?: -1L
                if (vaccine.text.isBlank() || daysAhead < 0) {
                    toast("Enter valid health details")
                    return@setPositiveButton
                }
                db.addHealth(
                    cattle[cowSpinner.selectedItemPosition].id,
                    vaccine.text.toString().trim(),
                    System.currentTimeMillis(),
                    System.currentTimeMillis() + days(daysAhead),
                    notes.text.toString().trim()
                )
                showApp(Tab.HEALTH)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun card(heading: String, body: String, accent: Int): LinearLayout {
        val card = LinearLayout(this).vertical().pad(16).apply {
            setBackgroundColor(Color.WHITE)
        }
        card.addView(text(heading, 18, accent).bold())
        card.addView(text(body, 14, Color.DKGRAY).withTop(6))
        return card
    }

    private fun statsRow(items: List<Pair<String, String>>): LinearLayout {
        val row = LinearLayout(this).horizontal()
        items.forEach { item ->
            val cell = LinearLayout(this).vertical().pad(14).apply {
                setBackgroundColor(Color.WHITE)
                gravity = Gravity.CENTER
            }
            cell.addView(text(item.second, 22, green).bold())
            cell.addView(text(item.first, 13, Color.GRAY))
            row.addView(cell, LinearLayout.LayoutParams(0, dp(86), 1f).apply { setMargins(dp(4), 0, dp(4), 0) })
        }
        return row
    }

    private fun title(value: String, size: Int) = text(value, size, ink).bold()
    private fun section(value: String) = text(value, 18, ink).bold()

    private fun text(value: String, size: Int, color: Int): TextView = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(color)
        setLineSpacing(2f, 1.08f)
    }

    private fun input(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        textSize = 16f
        setSingleLine(true)
        setTextColor(ink)
        setHintTextColor(Color.GRAY)
        setPadding(dp(12), dp(8), dp(12), dp(8))
    }

    private fun primaryButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 15f
        setTextColor(Color.WHITE)
        setBackgroundColor(green)
        minHeight = dp(48)
    }

    private fun secondaryButton(label: String): Button = Button(this).apply {
        text = label
        textSize = 15f
        setTextColor(green)
        setBackgroundColor(Color.WHITE)
        minHeight = dp(48)
    }

    private fun pageScroll() = ScrollView(this).apply { setBackgroundColor(surface) }
    private fun pageBox() = LinearLayout(this).vertical().pad(18)
    private fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_SHORT).show()
    private fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    private fun date(time: Long): String = SimpleDateFormat("dd MMM yyyy", Locale.US).format(Date(time))
    private fun days(count: Long): Long = count * 24L * 60L * 60L * 1000L
    private fun format(value: Double): String = if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchWrap() = ViewGroup.LayoutParams(-1, -2)

    private fun View.withTop(top: Int): View = apply {
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(0, dp(top), 0, 0) }
    }

    private fun TextView.bold(): TextView = apply { setTypeface(typeface, android.graphics.Typeface.BOLD) }
    private fun LinearLayout.vertical(): LinearLayout = apply { orientation = LinearLayout.VERTICAL }
    private fun LinearLayout.horizontal(): LinearLayout = apply { orientation = LinearLayout.HORIZONTAL }
    private fun LinearLayout.pad(all: Int): LinearLayout = apply { setPadding(dp(all), dp(all), dp(all), dp(all)) }

    enum class Tab(val label: String) {
        HOME("Home"),
        CATTLE("Cattle"),
        MILK("Milk"),
        HEALTH("Health"),
        ANALYTICS("Stats"),
        SETTINGS("More")
    }
}

class AnalyticsChartView(context: Context, private val entries: List<MilkEntry>) : View(context) {
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(180, 190, 183)
        strokeWidth = 2f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(31, 122, 77)
        strokeWidth = 5f
        style = Paint.Style.STROKE
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.DKGRAY
        textSize = 28f
    }

    init {
        setBackgroundColor(Color.WHITE)
        minimumHeight = 280
        setPadding(28, 28, 28, 28)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), 320)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val left = paddingLeft.toFloat()
        val top = paddingTop.toFloat()
        val right = width - paddingRight.toFloat()
        val bottom = height - paddingBottom.toFloat() - 30f
        canvas.drawLine(left, bottom, right, bottom, axisPaint)
        canvas.drawLine(left, top, left, bottom, axisPaint)

        if (entries.isEmpty()) {
            canvas.drawText("No milk data yet", left + 20f, top + 80f, textPaint)
            return
        }
        val values = entries.takeLast(14).map { it.total.toFloat() }
        val maxValue = max(1f, values.maxOrNull() ?: 1f)
        val stepX = if (values.size == 1) 0f else (right - left) / (values.size - 1)
        var previousX = left
        var previousY = bottom - (values.first() / maxValue) * (bottom - top)
        values.forEachIndexed { index, value ->
            val x = left + index * stepX
            val y = bottom - (value / maxValue) * (bottom - top)
            if (index > 0) canvas.drawLine(previousX, previousY, x, y, linePaint)
            canvas.drawCircle(x, y, 6f, linePaint)
            previousX = x
            previousY = y
        }
        canvas.drawText("Last ${values.size} milk entries", left + 10f, height - 22f, textPaint)
    }
}

class DairyDb(context: Context) : SQLiteOpenHelper(context, "dairy_profit_tracker.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE users(username TEXT PRIMARY KEY, password_hash TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE cattle(id INTEGER PRIMARY KEY AUTOINCREMENT, tag TEXT NOT NULL UNIQUE, name TEXT NOT NULL, age REAL NOT NULL, breed TEXT NOT NULL, status TEXT NOT NULL, created_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE milk(id INTEGER PRIMARY KEY AUTOINCREMENT, cattle_id INTEGER NOT NULL, date TEXT NOT NULL, morning REAL NOT NULL, evening REAL NOT NULL, recorded_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE health(id INTEGER PRIMARY KEY AUTOINCREMENT, cattle_id INTEGER NOT NULL, vaccine TEXT NOT NULL, done_at INTEGER NOT NULL, due_at INTEGER NOT NULL, notes TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS users")
        db.execSQL("DROP TABLE IF EXISTS cattle")
        db.execSQL("DROP TABLE IF EXISTS milk")
        db.execSQL("DROP TABLE IF EXISTS health")
        onCreate(db)
    }

    fun userExists(username: String): Boolean = readableDatabase.rawQuery("SELECT username FROM users WHERE username=?", arrayOf(username)).use { it.moveToFirst() }

    fun createUser(username: String, password: String) {
        writableDatabase.insert("users", null, ContentValues().apply {
            put("username", username)
            put("password_hash", hash(password))
            put("created_at", System.currentTimeMillis())
        })
    }

    fun validateUser(username: String, password: String): Boolean {
        return readableDatabase.rawQuery("SELECT password_hash FROM users WHERE username=?", arrayOf(username)).use {
            it.moveToFirst() && it.getString(0) == hash(password)
        }
    }

    fun cattleCount(): Int = readableDatabase.rawQuery("SELECT COUNT(*) FROM cattle", null).use {
        it.moveToFirst()
        it.getInt(0)
    }

    fun addCattle(tag: String, name: String, age: Double, breed: String, status: String): Long {
        return writableDatabase.insert("cattle", null, ContentValues().apply {
            put("tag", tag)
            put("name", name)
            put("age", age)
            put("breed", breed)
            put("status", status)
            put("created_at", System.currentTimeMillis())
        })
    }

    fun updateCattle(id: Long, tag: String, name: String, age: Double, breed: String, status: String) {
        writableDatabase.update("cattle", ContentValues().apply {
            put("tag", tag)
            put("name", name)
            put("age", age)
            put("breed", breed)
            put("status", status)
        }, "id=?", arrayOf(id.toString()))
    }

    fun getCattle(): List<Cattle> {
        return readableDatabase.rawQuery("SELECT id, tag, name, age, breed, status, created_at FROM cattle ORDER BY created_at DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) add(Cattle(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getString(4), c.getString(5), c.getLong(6)))
            }
        }
    }

    fun getCattle(id: Long): Cattle? {
        return readableDatabase.rawQuery("SELECT id, tag, name, age, breed, status, created_at FROM cattle WHERE id=?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) Cattle(c.getLong(0), c.getString(1), c.getString(2), c.getDouble(3), c.getString(4), c.getString(5), c.getLong(6)) else null
        }
    }

    fun addMilk(cattleId: Long, date: String, morning: Double, evening: Double) {
        writableDatabase.insert("milk", null, ContentValues().apply {
            put("cattle_id", cattleId)
            put("date", date)
            put("morning", morning)
            put("evening", evening)
            put("recorded_at", System.currentTimeMillis())
        })
    }

    fun getMilk(): List<MilkEntry> {
        return readableDatabase.rawQuery("SELECT id, cattle_id, date, morning, evening FROM milk ORDER BY date DESC, recorded_at DESC", null).use { c ->
            buildList {
                while (c.moveToNext()) add(MilkEntry(c.getLong(0), c.getLong(1), c.getString(2), c.getDouble(3), c.getDouble(4)))
            }
        }
    }

    fun getMilkForDate(date: String): List<MilkEntry> = getMilk().filter { it.date == date }

    fun latestMilk(cattleId: Long): MilkEntry? {
        return readableDatabase.rawQuery("SELECT id, cattle_id, date, morning, evening FROM milk WHERE cattle_id=? ORDER BY date DESC, recorded_at DESC LIMIT 1", arrayOf(cattleId.toString())).use { c ->
            if (c.moveToFirst()) MilkEntry(c.getLong(0), c.getLong(1), c.getString(2), c.getDouble(3), c.getDouble(4)) else null
        }
    }

    fun addHealth(cattleId: Long, vaccine: String, doneAt: Long, dueAt: Long, notes: String) {
        writableDatabase.insert("health", null, ContentValues().apply {
            put("cattle_id", cattleId)
            put("vaccine", vaccine)
            put("done_at", doneAt)
            put("due_at", dueAt)
            put("notes", notes)
        })
    }

    fun getHealth(): List<HealthEntry> {
        return readableDatabase.rawQuery("SELECT id, cattle_id, vaccine, done_at, due_at, notes FROM health ORDER BY due_at ASC", null).use { c ->
            buildList {
                while (c.moveToNext()) add(HealthEntry(c.getLong(0), c.getLong(1), c.getString(2), c.getLong(3), c.getLong(4), c.getString(5)))
            }
        }
    }

    fun getDueHealth(): List<HealthEntry> {
        val threshold = System.currentTimeMillis() + 7L * 24L * 60L * 60L * 1000L
        return getHealth().filter { it.dueAt <= threshold }
    }

    private fun hash(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }
}
