package com.hamzah.blaze.transfer

import com.hamzah.blaze.i18n.BlazeStrings
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class TransferTextTest {
    @Test
    fun everyTransferErrorKeyHasArabicCopy() {
        val keys = listOf(
            "No files selected",
            "Too many files",
            "Invalid file",
            "Invalid transfer request",
            "Protocol version not supported",
            "Identity mismatch",
            "Not enough storage space",
            "Receiver is not available",
            "Could not start receiving",
            "Connect to the same Wi-Fi or hotspot",
            "Connection interrupted",
            "Could not connect",
            "Invalid response",
            "Receiver declined",
            "Superseded",
            "Canceled by sender",
            "Canceled by receiver",
            "Incomplete transfer",
            "File verification failed",
            "Could not save files",
            "File changed",
            "File not found",
            "Request timed out",
            "Unknown message",
            "Session not available",
            "Transfer failed"
        )
        for (key in keys) {
            assertNotEquals("Missing Arabic transfer text for: $key", key, BlazeStrings.arabic(key))
        }
    }

    @Test
    fun transferScreensAndScannerUseArabicCopy() {
        val keys = listOf(
            "Media transfer",
            "Send",
            "Receive",
            "Choose from your collections",
            "Scan QR code",
            "Scan the receiver's QR code",
            "Point the camera at the receiver's QR code.",
            "Selected files",
            "Add more",
            "Nothing selected",
            "Remove",
            "Ready to receive",
            "Waiting for approval",
            "Transferring…",
            "Reconnecting…",
            "Verifying files…",
            "Files saved to Transferred files",
            "+%d more",
            "%s/s"
        )
        for (key in keys) {
            assertNotEquals("Missing Arabic transfer copy for: $key", key, BlazeStrings.arabic(key))
        }
    }

    @Test
    fun transferredCollectionUsesLocalizedDefaultName() {
        assertEquals(
            "الملفات المنقولة",
            BlazeStrings.arabicCollectionName(TRANSFERRED_DEFAULT_NAME, "TRANSFERRED")
        )
        assertEquals("اسم مخصص", BlazeStrings.arabicCollectionName("اسم مخصص", "TRANSFERRED"))
    }
}
