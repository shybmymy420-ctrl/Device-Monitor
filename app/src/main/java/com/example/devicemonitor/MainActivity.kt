package com.example.devicemonitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.devicemonitor.databinding.ActivityMainBinding
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private var _binding: ActivityMainBinding? = null

    private val binding: ActivityMainBinding
        get() = checkNotNull(_binding)

    private val handler = Handler(Looper.getMainLooper())

    private var previousTotal: Long = 0
    private var previousIdle: Long = 0
    private var firstCpuReading = true

    private val updateTask = object : Runnable {
        override fun run() {
            updateDeviceInfo()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        _binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.cpuInfo.text =
            "${Build.MODEL} • ${Runtime.getRuntime().availableProcessors()} CPU cores"

        binding.startOverlayButton.setOnClickListener {
            startGameTurbo()
        }

        updateDeviceInfo()
    }

    private fun startGameTurbo() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            !Settings.canDrawOverlays(this)
        ) {
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )

            startActivity(permissionIntent)
            return
        }

        try {
            val serviceIntent = Intent(
                this,
                FloatingGameService::class.java
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }

            Toast.makeText(
                this,
                "Game Turbo started",
                Toast.LENGTH_SHORT
            ).show()

        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Could not start Game Turbo: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onResume() {
        super.onResume()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            Settings.canDrawOverlays(this)
        ) {
            binding.startOverlayButton.text = "⚡ START GAME TURBO"
        }
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(updateTask)
        handler.post(updateTask)
    }

    override fun onStop() {
        handler.removeCallbacks(updateTask)
        super.onStop()
    }

    private fun updateDeviceInfo() {
        updateRAM()
        updateStorage()
        updateCPU()
        updateBattery()

        val time = SimpleDateFormat(
            "HH:mm:ss",
            Locale.getDefault()
        ).format(Date())

        binding.lastUpdate.text = "Last update: $time"
    }

    private fun updateRAM() {
        try {
            val activityManager =
                getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)

            val total = memoryInfo.totalMem
            val available = memoryInfo.availMem
            val used = total - available

            val percent = if (total > 0) {
                ((used.toDouble() / total) * 100).toInt()
            } else {
                0
            }

            binding.ramUsed.text =
                "${formatBytes(used)} / ${formatBytes(total)}"

            binding.ramAvailable.text =
                "Available: ${formatBytes(available)}"

            binding.ramProgress.progress = percent

        } catch (e: Exception) {
            binding.ramUsed.text = "Unavailable"
            binding.ramAvailable.text = e.message ?: "RAM error"
        }
    }

    private fun updateStorage() {
        try {
            val path = Environment.getDataDirectory()
            val stat = StatFs(path.path)

            val total = stat.totalBytes
            val available = stat.availableBytes
            val used = total - available

            val percent = if (total > 0) {
                ((used.toDouble() / total) * 100).toInt()
            } else {
                0
            }

            binding.storageUsed.text =
                "${formatBytes(used)} / ${formatBytes(total)}"

            binding.storageAvailable.text =
                "Available: ${formatBytes(available)}"

            binding.storageProgress.progress = percent

        } catch (e: Exception) {
            binding.storageUsed.text = "Unavailable"
            binding.storageAvailable.text = e.message ?: "Storage error"
        }
    }

    private fun updateCPU() {
        try {
            RandomAccessFile("/proc/stat", "r").use { reader ->

                val line = reader.readLine()
                val values = line.trim()
                    .split(Regex("\\s+"))

                if (values.size < 8) {
                    binding.cpuUsage.text = "Unavailable"
                    return
                }

                val numbers = values.drop(1).map {
                    it.toLong()
                }

                val total = numbers.sum()
                val idle = numbers[3] +
                    if (numbers.size > 4) numbers[4] else 0L

                if (firstCpuReading) {
                    previousTotal = total
                    previousIdle = idle
                    firstCpuReading = false

                    binding.cpuUsage.text = "Measuring..."
                    return
                }

                val totalDiff = total - previousTotal
                val idleDiff = idle - previousIdle

                previousTotal = total
                previousIdle = idle

                if (totalDiff > 0) {
                    val usage = (
                        (totalDiff - idleDiff).toDouble() /
                            totalDiff * 100
                    ).toInt().coerceIn(0, 100)

                    binding.cpuUsage.text = "$usage%"
                    binding.cpuProgress.progress = usage
                }
            }

        } catch (e: Exception) {
            binding.cpuUsage.text = "Unavailable"
            binding.cpuInfo.text =
                "CPU statistics are not accessible"
        }
    }

    private fun updateBattery() {
        try {
            val intent = registerReceiver(
                null,
                IntentFilter(Intent.ACTION_BATTERY_CHANGED)
            )

            if (intent == null) {
                binding.batteryLevel.text = "Unavailable"
                return
            }

            val level = intent.getIntExtra(
                BatteryManager.EXTRA_LEVEL, -1
            )

            val scale = intent.getIntExtra(
                BatteryManager.EXTRA_SCALE, 100
            )

            val percent = if (level >= 0 && scale > 0) {
                level * 100 / scale
            } else {
                -1
            }

            val temperature = intent.getIntExtra(
                BatteryManager.EXTRA_TEMPERATURE, -1
            )

            val status = intent.getIntExtra(
                BatteryManager.EXTRA_STATUS,
                BatteryManager.BATTERY_STATUS_UNKNOWN
            )

            val charging = when (status) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                BatteryManager.BATTERY_STATUS_FULL -> "Full"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
                else -> "Unknown"
            }

            binding.batteryLevel.text =
                if (percent >= 0) "$percent%" else "Unknown"

            val tempText = if (temperature >= 0) {
                " • ${temperature / 10.0}°C"
            } else {
                ""
            }

            binding.batteryStatus.text =
                charging + tempText

        } catch (e: Exception) {
            binding.batteryLevel.text = "Unavailable"
            binding.batteryStatus.text =
                "Battery information unavailable"
        }
    }

    private fun formatBytes(bytes: Long): String {
        val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)

        return if (gb >= 1) {
            String.format(Locale.US, "%.2f GB", gb)
        } else {
            val mb = bytes.toDouble() / (1024.0 * 1024.0)
            String.format(Locale.US, "%.1f MB", mb)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(updateTask)
        _binding = null
        super.onDestroy()
    }
}
