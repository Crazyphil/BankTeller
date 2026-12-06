package it.kapfer.bankteller.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Pins the sign/indicator convention resolved for design D8.
 *
 * The fixtures below are **recorded Enable Banking transaction payload pairs**
 * from EB's published sample transaction data (`enablebanking.com/sample-data/`,
 * the synthetic connector output the sandbox surfaces): 611 transactions, of
 * which 439 are `DBIT` and 172 `CRDT` — **zero** amount strings carry a sign,
 * i.e. the amount is an unsigned magnitude and `credit_debit_indicator` carries
 * the direction. EB's transaction-sync guide states the same. A few real pairs
 * are recorded here so this test fails loudly if either the mapper or the
 * convention changes.
 */
class TransactionSignTest {

    /**
     * Recorded `(amount string, indicator)` pairs from EB's published sample
     * data (DKK connector). Both directions, including amounts with decimals.
     */
    private val recordedSamplePairs = listOf(
        "88.0" to "DBIT",
        "255.0" to "DBIT",
        "40.0" to "DBIT",
        "100.0" to "DBIT",
        "49.0" to "DBIT",
        "290.09" to "DBIT",
        "200.0" to "CRDT",
        "24.0" to "CRDT",
        "4.0" to "CRDT",
        "18350.0" to "CRDT",
        "89.0" to "CRDT",
        "843.99" to "CRDT",
    )

    @Test
    fun `pinned convention - recorded sample amounts carry no sign and the indicator decides`() {
        recordedSamplePairs.forEach { (amount, indicator) ->
            val reconciled = TransactionSign.reconcile(amount, indicator)
            assertFalse(
                amount.startsWith("-") || amount.startsWith("+"),
                "Pinned EB sample data must carry unsigned amounts; got '$amount'",
            )
            assertFalse(reconciled.mismatch, "An unsigned amount can never mismatch the indicator ($amount/$indicator)")
            assertEquals(amount, reconciled.magnitude, "The magnitude must be the verbatim sample amount")
            assertEquals(amount, reconciled.amountString, "The raw amount string must be preserved verbatim")
            assertEquals(
                if (indicator == "DBIT") "-$amount" else "+$amount",
                reconciled.displayAmount,
                "The display sign must come from the indicator ($amount/$indicator)",
            )
        }
    }

    @Test
    fun `pinned convention - DBIT sample amounts display as debits`() {
        val reconciled = TransactionSign.reconcile("88.0", "DBIT")
        assertEquals('-', reconciled.sign)
        assertEquals("88.0", reconciled.magnitude)
        assertEquals("-88.0", reconciled.displayAmount)
        assertFalse(reconciled.mismatch)
    }

    @Test
    fun `pinned convention - CRDT sample amounts display as credits`() {
        val reconciled = TransactionSign.reconcile("18350.0", "CRDT")
        assertEquals('+', reconciled.sign)
        assertEquals("18350.0", reconciled.magnitude)
        assertEquals("+18350.0", reconciled.displayAmount)
        assertFalse(reconciled.mismatch)
    }

    @Test
    fun `pinned convention - EB API reference example CRDT 1_23`() {
        val reconciled = TransactionSign.reconcile("1.23", "CRDT")
        assertEquals("+1.23", reconciled.displayAmount)
        assertFalse(reconciled.mismatch)
    }

    @Test
    fun `signed amount strings that agree with the indicator are not a mismatch`() {
        // A bank that DOES sign its amounts (Berlin Group style) still agrees
        // with the indicator: DBIT negative, CRDT positive.
        val debit = TransactionSign.reconcile("-49.90", "DBIT")
        assertEquals('-', debit.sign)
        assertEquals("49.90", debit.magnitude)
        assertEquals("-49.90", debit.displayAmount)
        assertFalse(debit.mismatch, "DBIT with a negative string agrees with the indicator")

        val credit = TransactionSign.reconcile("+2450.00", "CRDT")
        assertEquals('+', credit.sign)
        assertEquals("2450.00", credit.magnitude)
        assertEquals("+2450.00", credit.displayAmount)
        assertFalse(credit.mismatch, "CRDT with a positive string agrees with the indicator")
    }

    @Test
    fun `amount-string sign contradicting the indicator is reported while the indicator wins`() {
        val debit = TransactionSign.reconcile("+12.00", "DBIT")
        assertEquals('-', debit.sign, "The indicator wins over a contradictory amount sign")
        assertEquals("-12.00", debit.displayAmount)
        assertTrue(debit.mismatch, "DBIT with an explicit plus sign is a cross-check mismatch")
        assertEquals("+12.00", debit.amountString, "The raw contradictory string is still preserved verbatim")

        val credit = TransactionSign.reconcile("-12.00", "CRDT")
        assertEquals('+', credit.sign, "The indicator wins over a contradictory amount sign")
        assertEquals("+12.00", credit.displayAmount)
        assertTrue(credit.mismatch, "CRDT with an explicit minus sign is a cross-check mismatch")
    }

    @Test
    fun `null indicator falls back to the amount-string sign and never invents one`() {
        val negative = TransactionSign.reconcile("-12.30", null)
        assertEquals('-', negative.sign)
        assertEquals("12.30", negative.magnitude)
        assertEquals("-12.30", negative.displayAmount)
        assertFalse(negative.mismatch)

        val unsigned = TransactionSign.reconcile("12.30", null)
        assertNull(unsigned.sign, "Without an indicator and without a string sign, no sign may be invented")
        assertEquals("12.30", unsigned.magnitude)
        assertEquals("12.30", unsigned.displayAmount, "The raw string must survive unchanged")
        assertFalse(unsigned.mismatch)
    }

    @Test
    fun `null or blank amount yields no signed amount`() {
        assertEquals("", TransactionSign.displayAmount(null, "DBIT"))
        assertEquals("", TransactionSign.displayAmount("", "DBIT"))
        assertEquals("", TransactionSign.reconcile(null, "DBIT").magnitude)
        assertEquals('-', TransactionSign.reconcile(null, "DBIT").sign)
    }

    @Test
    fun `zero amounts keep the indicator sign`() {
        assertEquals("-0.00", TransactionSign.displayAmount("0.00", "DBIT"))
        assertEquals("+0.00", TransactionSign.displayAmount("0.00", "CRDT"))
    }
}
