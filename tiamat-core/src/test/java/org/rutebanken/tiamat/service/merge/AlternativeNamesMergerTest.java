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

package org.rutebanken.tiamat.service.merge;

import org.junit.Test;
import org.rutebanken.tiamat.model.AlternativeName;
import org.rutebanken.tiamat.model.EmbeddableMultilingualString;
import org.rutebanken.tiamat.model.NameTypeEnumeration;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

public class AlternativeNamesMergerTest {

    private final AlternativeNamesMerger merger = new AlternativeNamesMerger();

    @Test
    public void differentTranslationInSameLanguageIsNotCopied() {
        List<AlternativeName> target = names(name("A", "sv", NameTypeEnumeration.TRANSLATION));
        merger.mergeAlternativeNames(names(name("B", "sv", NameTypeEnumeration.TRANSLATION)), target);
        assertThat(target).extracting(a -> a.getName().getValue()).containsExactly("A");
    }

    @Test
    public void equalTranslationIsNotCopied() {
        List<AlternativeName> target = names(name("A", "sv", NameTypeEnumeration.TRANSLATION));
        merger.mergeAlternativeNames(names(name("A", "sv", NameTypeEnumeration.TRANSLATION)), target);
        assertThat(target).hasSize(1);
    }

    @Test
    public void differentAliasesInSameLanguageAreBothKept() {
        List<AlternativeName> target = names(name("A", "sv", NameTypeEnumeration.ALIAS));
        merger.mergeAlternativeNames(names(name("B", "sv", NameTypeEnumeration.ALIAS)), target);
        assertThat(target).extracting(a -> a.getName().getValue()).containsExactly("A", "B");
    }

    @Test
    public void differentLabelsInSameLanguageAreBothKept() {
        List<AlternativeName> target = names(name("A", "sv", NameTypeEnumeration.LABEL));
        merger.mergeAlternativeNames(names(name("B", "sv", NameTypeEnumeration.LABEL)), target);
        assertThat(target).extracting(a -> a.getName().getValue()).containsExactly("A", "B");
    }

    @Test
    public void equalAliasIsNotCopied() {
        List<AlternativeName> target = names(name("A", "sv", NameTypeEnumeration.ALIAS));
        merger.mergeAlternativeNames(names(name("A", "sv", NameTypeEnumeration.ALIAS)), target);
        assertThat(target).hasSize(1);
    }

    @Test
    public void translationInOtherLanguageIsCopied() {
        List<AlternativeName> target = names(name("A", "sv", NameTypeEnumeration.TRANSLATION));
        merger.mergeAlternativeNames(names(name("C", "fi", NameTypeEnumeration.TRANSLATION)), target);
        assertThat(target).extracting(a -> a.getName().getValue()).containsExactly("A", "C");
    }

    private static List<AlternativeName> names(AlternativeName... alternativeNames) {
        return new ArrayList<>(List.of(alternativeNames));
    }

    private static AlternativeName name(String value, String lang, NameTypeEnumeration type) {
        AlternativeName alternativeName = new AlternativeName();
        alternativeName.setName(new EmbeddableMultilingualString(value, lang));
        alternativeName.setNameType(type);
        return alternativeName;
    }
}
