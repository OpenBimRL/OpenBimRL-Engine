package de.rub.bi.inf.openbimrl.utils;

import de.rub.bi.inf.model.RuleBase;
import de.rub.bi.inf.openbimrl.BIMRuleType;
import de.rub.bi.inf.openbimrl.OpenBIMRLType;
import de.rub.bi.inf.openbimrl.OpenRule;
import de.rub.bi.inf.openbimrl.io.OpenBimRLReader.UnsupportedSchemaException;

import javax.xml.bind.JAXBException;
import javax.xml.stream.XMLStreamException;
import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * Loads updated OpenBimRL documents ({@code OpenBIMRL} / {@code openBIMRLType}) into the rule base.
 * Legacy bare {@code BIMRule} files are rejected.
 *
 * @author Marcel Stepien, Andre Vonthron
 */
public class OpenBimRLReader {

    public OpenBimRLReader(List<File> files) {
        for (File f : files) {
            try {
                OpenBIMRLType document = de.rub.bi.inf.openbimrl.io.OpenBimRLReader.readFromFile(f.getAbsolutePath());
                for (BIMRuleType bimRuleType : document.getBIMRule()) {
                    OpenRule openRule = new OpenRule(bimRuleType.getModelCheck(), bimRuleType.getPrecalculations());
                    RuleBase.getInstance().addRule(openRule);
                }
            } catch (UnsupportedSchemaException e) {
                throw e;
            } catch (IOException | JAXBException | XMLStreamException e) {
                e.printStackTrace();
            }
        }
    }
}
