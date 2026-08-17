package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.ContentType
import com.example.data.model.TransferDirection
import com.example.data.model.TransferItem
import com.example.data.model.TransferStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("LocalShare", appName)
  }

  @Test
  fun `test transfer item progress and formatted size`() {
    val item = TransferItem(
      id = "test_1",
      transferId = "transfer_123",
      direction = TransferDirection.SEND,
      targetDeviceId = "dev_1",
      targetDeviceName = "Pixel 8",
      targetDeviceIp = "192.168.43.100",
      contentType = ContentType.VIDEO,
      contentName = "vacation_video.mp4",
      contentUriOrPath = "/storage/emulated/0/Movies/vacation_video.mp4",
      sizeBytes = 104857600L, // 100 MB
      bytesTransferred = 52428800L, // 50 MB
      speedBytesPerSec = 20971520L, // 20 MB/s
      status = TransferStatus.TRANSFERRING
    )

    assertEquals(0.5f, item.progress, 0.01f)
    assertTrue(item.formattedSize.contains("MB") || item.formattedSize.contains("100"))
    assertTrue(item.formattedSpeed.contains("MB/s") || item.formattedSpeed.contains("20"))
  }
}
