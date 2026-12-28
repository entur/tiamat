/*
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by
 * the European Commission - subsequent versions of the EUPL (the "Licence");
 * You may not use this work except in compliance with the Licence.
 * You may obtain a copy of the Licence at:
 *
 *   https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the Licence is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the Licence for the specific language governing permissions and
 * limitations under the Licence.
 */

package org.rutebanken.tiamat.versioning.util;

import org.junit.Test;
import org.rutebanken.tiamat.model.EmbeddableMultilingualString;
import org.rutebanken.tiamat.model.LimitationStatusEnumeration;
import org.rutebanken.tiamat.model.Quay;
import org.rutebanken.tiamat.model.StopPlace;

import static org.assertj.core.api.Assertions.assertThat;
import static org.rutebanken.tiamat.model.LimitationStatusEnumeration.TRUE;
import static org.rutebanken.tiamat.model.LimitationStatusEnumeration.UNKNOWN;

public class AccessibilityAssessmentOptimizerTactileGuidanceTest {

    /*
     * Limitations stored before tactileGuidanceAvailable existed have no value for it.
     * That must count as UNKNOWN, but a real difference between quays must be kept on the quays.
     */
    @Test
    public void missingTactileGuidanceEqualsUnknownButDiffersFromTrue() {
        AccessibilityAssessmentOptimizer optimizer = new AccessibilityAssessmentOptimizer();

        StopPlace equalStop = stopPlaceWithTactileGuidance(null, UNKNOWN);
        optimizer.optimizeAccessibilityAssessments(equalStop);
        assertThat(equalStop.getAccessibilityAssessment()).isNotNull();

        StopPlace differentStop = stopPlaceWithTactileGuidance(null, TRUE);
        optimizer.optimizeAccessibilityAssessments(differentStop);
        assertThat(differentStop.getAccessibilityAssessment()).isNull();
        assertThat(differentStop.getQuays()).allMatch(quay -> quay.getAccessibilityAssessment() != null);
    }

    private StopPlace stopPlaceWithTactileGuidance(LimitationStatusEnumeration first, LimitationStatusEnumeration second) {
        StopPlace stopPlace = new StopPlace();
        for (LimitationStatusEnumeration tactileGuidance : new LimitationStatusEnumeration[]{first, second}) {
            Quay quay = new Quay();
            quay.setName(new EmbeddableMultilingualString("quay" + stopPlace.getQuays().size()));
            quay.setAccessibilityAssessment(AccessibilityAssessmentOptimizerTest.createAccessibilityAssessment(TRUE, TRUE, TRUE, TRUE, TRUE, TRUE));
            quay.getAccessibilityAssessment().getLimitations().getFirst().setTactileGuidanceAvailable(tactileGuidance);
            stopPlace.getQuays().add(quay);
        }
        return stopPlace;
    }
}
