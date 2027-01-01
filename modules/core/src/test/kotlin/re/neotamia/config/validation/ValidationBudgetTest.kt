package re.neotamia.config.validation

import org.junit.jupiter.api.io.TempDir
import re.neotamia.config.lastValidationNanos
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

/** A section of 90 keys of the budget model. */
class BudgetSection {
    var key0: Int = 1
    var key1: String = "text"
    var key2: Double = 0.5
    var key3: Boolean = true
    var key4: Long = 2L
    var key5: Int = 1
    var key6: String = "text"
    var key7: Double = 0.5
    var key8: Boolean = true
    var key9: Long = 2L
    var key10: Int = 1
    var key11: String = "text"
    var key12: Double = 0.5
    var key13: Boolean = true
    var key14: Long = 2L
    var key15: Int = 1
    var key16: String = "text"
    var key17: Double = 0.5
    var key18: Boolean = true
    var key19: Long = 2L
    var key20: Int = 1
    var key21: String = "text"
    var key22: Double = 0.5
    var key23: Boolean = true
    var key24: Long = 2L
    var key25: Int = 1
    var key26: String = "text"
    var key27: Double = 0.5
    var key28: Boolean = true
    var key29: Long = 2L
    var key30: Int = 1
    var key31: String = "text"
    var key32: Double = 0.5
    var key33: Boolean = true
    var key34: Long = 2L
    var key35: Int = 1
    var key36: String = "text"
    var key37: Double = 0.5
    var key38: Boolean = true
    var key39: Long = 2L
    var key40: Int = 1
    var key41: String = "text"
    var key42: Double = 0.5
    var key43: Boolean = true
    var key44: Long = 2L
    var key45: Int = 1
    var key46: String = "text"
    var key47: Double = 0.5
    var key48: Boolean = true
    var key49: Long = 2L
    var key50: Int = 1
    var key51: String = "text"
    var key52: Double = 0.5
    var key53: Boolean = true
    var key54: Long = 2L
    var key55: Int = 1
    var key56: String = "text"
    var key57: Double = 0.5
    var key58: Boolean = true
    var key59: Long = 2L
    var key60: Int = 1
    var key61: String = "text"
    var key62: Double = 0.5
    var key63: Boolean = true
    var key64: Long = 2L
    var key65: Int = 1
    var key66: String = "text"
    var key67: Double = 0.5
    var key68: Boolean = true
    var key69: Long = 2L
    var key70: Int = 1
    var key71: String = "text"
    var key72: Double = 0.5
    var key73: Boolean = true
    var key74: Long = 2L
    var key75: Int = 1
    var key76: String = "text"
    var key77: Double = 0.5
    var key78: Boolean = true
    var key79: Long = 2L
    var key80: Int = 1
    var key81: String = "text"
    var key82: Double = 0.5
    var key83: Boolean = true
    var key84: Long = 2L
    var key85: Int = 1
    var key86: String = "text"
    var key87: Double = 0.5
    var key88: Boolean = true
    var key89: Long = 2L
}

/** An item of 10 keys of the budget model. */
class BudgetItem {
    var field0: Int = 1
    var field1: String = "text"
    var field2: Double = 0.5
    var field3: Boolean = true
    var field4: Long = 2L
    var field5: Int = 1
    var field6: String = "text"
    var field7: Double = 0.5
    var field8: Boolean = true
    var field9: Long = 2L
}

/** A model of 1,000 keys: 10 sections of 90 keys and a list of 10 items of 10 keys. */
class BudgetModel {
    var section0: BudgetSection = BudgetSection()
    var section1: BudgetSection = BudgetSection()
    var section2: BudgetSection = BudgetSection()
    var section3: BudgetSection = BudgetSection()
    var section4: BudgetSection = BudgetSection()
    var section5: BudgetSection = BudgetSection()
    var section6: BudgetSection = BudgetSection()
    var section7: BudgetSection = BudgetSection()
    var section8: BudgetSection = BudgetSection()
    var section9: BudgetSection = BudgetSection()
    var items: List<BudgetItem> = List(10) { BudgetItem() }
}

/**
 * The time the validation adds to a load (SC-005, research R14 of spec 002): below 50 ms for each of 20
 * loads after the first, which generates the schema. An accepted exception to principle V: it measures.
 */
class ValidationBudgetTest {
    @TempDir
    lateinit var tempDir: Path

    @Test
    fun theValidationOfAThousandKeysTakesLessThanFiftyMillisecondsPerLoad() {
        val ntConfig = validationNtConfig()
        val file = tempDir.resolve("budget.yml")
        ntConfig.save(file, BudgetModel()).close()
        ntConfig.load(file, BudgetModel::class.java)

        val validations = mutableListOf<Long>()
        val loads = mutableListOf<Long>()
        repeat(20) {
            val start = System.nanoTime()
            ntConfig.load(file, BudgetModel::class.java)
            loads.add(System.nanoTime() - start)
            validations.add(lastValidationNanos(ntConfig))
        }

        println("validation ms: " + validations.joinToString { String.format(java.util.Locale.ROOT, "%.2f", it / 1e6) })
        println("load ms: " + loads.joinToString { String.format(java.util.Locale.ROOT, "%.2f", it / 1e6) })
        for ((index, nanos) in validations.withIndex()) assertTrue(nanos < 50_000_000, "load ${index + 1}: ${nanos / 1e6} ms")
    }
}
