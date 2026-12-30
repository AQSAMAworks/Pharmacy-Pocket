package com.aqsama.pharmacypocket.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PriceHistoryTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val item = Medicine("m", "tablets", "General", "Test", "", official = 1000, discounted = null, createdAt = 1000)

    @Test fun everyWayOfSavingRecordsThePriceAndUndoTakesTheRecordBack() = runBlocking {
        val repository = PharmacyRepository(context)
        try {
            assertEquals(emptyList<PriceChange>(), repository.saveMedicine(item).items.single().priceLog)
            // An editor hands over a fresh copy that knows nothing of the log.
            val first = repository.setSellingPrice("m", 1250).items.single()
            val second = repository.saveMedicine(item.copy(official = 1250).withFact(ImportField.WHOLESALE_PRICE, "900")).items.single()
            assertEquals(listOf(PriceKind.PACK, PriceKind.COST), second.priceLog.map { it.kind })
            assertEquals("1000".toBigDecimal(), first.priceLog.single().from)
            assertEquals(1000L, second.createdAt)
            val third = repository.saveMedicines(listOf(second.copy(official = 1500))).items.single()
            assertEquals(3, third.priceLog.size)
            assertEquals(second.priceLog, repository.revertMedicines(listOf(second), emptyList()).items.single().priceLog)
            val restored = BackupCodec.parse(repository.exportBackup()).medicines.single()
            assertEquals(second.priceLog, restored.priceLog)
        } finally { repository.close() }
    }

    @Test fun listsRememberTheDayTheyWereMade() = runBlocking {
        val before = System.currentTimeMillis()
        ImportedListStore(context).createManual("Stock")
        assertTrue(requireNotNull(ImportedListStore(context).lists().single().createdAt) >= before)
    }
}
