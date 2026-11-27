package de.rub.bi.inf.openbimrl.utils

import de.rub.bi.inf.model.RuleBase
import de.rub.bi.inf.openbimrl.OpenRule
import de.rub.bi.inf.openbimrl.io.UnsupportedSchemaException
import java.io.File

/**
 * Loads updated OpenBimRL documents (`OpenBIMRL` / `openBIMRLType`) into the rule base.
 * Legacy bare `BIMRule` files are rejected.
 */
class OpenBimRLReader(files: List<File>) {
    init {
        for (file in files) {
            try {
                val document = de.rub.bi.inf.openbimrl.io.OpenBimRLReader.readFromFile(file.absolutePath)
                for (rule in document.bimRule) {
                    RuleBase.getInstance().addRule(OpenRule(rule.modelCheck, rule.precalculations))
                }
            } catch (error: UnsupportedSchemaException) {
                throw error
            } catch (error: Exception) {
                error.printStackTrace()
            }
        }
    }
}
