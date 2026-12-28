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

package org.rutebanken.tiamat.exporter.async;

import jakarta.xml.bind.JAXBElement;
import org.entur.netex2.model.StopPlace;
import org.rutebanken.tiamat.exporter.params.ExportParams;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Iterator;
import java.util.Set;
import java.util.function.Consumer;

public class NetexReferenceRemovingIterator implements Iterator<StopPlace> {

    private static final Logger logger = LoggerFactory.getLogger(NetexReferenceRemovingIterator.class);

    public final Iterator<StopPlace> iterator;

    private final Set<String> exportedZoneKeys;

    private final Consumer<StopPlace> tariffZoneVersionRemover;

    private final Consumer<StopPlace> topographicPlaceVersionRemover;

    private final Consumer<StopPlace> fareZoneRefRemover;

    /**
     * @param exportedZoneKeys {@link #zoneKey} of every tariff zone and fare zone in the export
     */
    public NetexReferenceRemovingIterator(Iterator<StopPlace> iterator, ExportParams exportParams, Set<String> exportedZoneKeys) {
        this.iterator = iterator;
        this.exportedZoneKeys = exportedZoneKeys;
        Consumer<StopPlace> doNothingConsumer = s -> {};

        if (exportParams.getTariffZoneExportMode().equals(ExportParams.ExportMode.NONE)) {
            tariffZoneVersionRemover = stopPlace -> removeTariffZoneRefsVersion(stopPlace,"TariffZone");
        } else {
            tariffZoneVersionRemover = doNothingConsumer;
        }

        if(exportParams.getFareZoneExportMode().equals(ExportParams.ExportMode.NONE)) {
            fareZoneRefRemover = stopPlace -> removeTariffZoneRefsVersion(stopPlace,"FareZone");
        } else {
            fareZoneRefRemover = doNothingConsumer;
        }


        if (exportParams.getTopographicPlaceExportMode().equals(ExportParams.ExportMode.NONE)) {
            topographicPlaceVersionRemover = this::removeTopographicPlaceRef;
        } else {
            topographicPlaceVersionRemover = doNothingConsumer;
        }
    }

    @Override
    public boolean hasNext() {
        return iterator.hasNext();
    }

    @Override
    public StopPlace next() {
        StopPlace next = iterator.next();
        if(next != null) {
            tariffZoneVersionRemover.accept(next);
            fareZoneRefRemover.accept(next);
            topographicPlaceVersionRemover.accept(next);
            removeMissingZoneVersions(next);
        }
        return next;
    }

    public static String zoneKey(String ref, String version) {
        return ref + "|" + version;
    }

    /**
     * A zone version can be gone, for example after a replica import replaced it. Older stop place
     * versions still refer to it, and that reference fails the schema keyref. Without the version, the
     * reference means the current zone, which the export holds.
     */
    private void removeMissingZoneVersions(StopPlace stopPlace) {
        if (stopPlace.getTariffZones() == null || stopPlace.getTariffZones().getTariffZoneRef() == null) {
            return;
        }
        stopPlace.getTariffZones().getTariffZoneRef().stream()
                .map(JAXBElement::getValue)
                .filter(ref -> ref.getVersion() != null && !exportedZoneKeys.contains(zoneKey(ref.getRef(), ref.getVersion())))
                .forEach(ref -> {
                    logger.debug("Stop place {} version {} refers to {} version {}, which is not in the export. Removing the version from the reference.",
                            stopPlace.getId(), stopPlace.getVersion(), ref.getRef(), ref.getVersion());
                    ref.setVersion(null);
                });
    }

    private void removeTariffZoneRefsVersion(StopPlace stopPlace, String type) {
        if(stopPlace.getTariffZones() != null && stopPlace.getTariffZones().getTariffZoneRef() != null) {
            stopPlace.getTariffZones().getTariffZoneRef().stream()
            .map(JAXBElement::getValue)
                    .forEach(tariffZoneRef -> {
                if(tariffZoneRef.getRef().contains(type)) {
                    tariffZoneRef.setVersion(null);
                }
            });
        }
    }

    private void removeTopographicPlaceRef(StopPlace stopPlace) {
        if(stopPlace.getTopographicPlaceRef() != null) {
            stopPlace.getTopographicPlaceRef().setVersion(null);
        }
    }
}
