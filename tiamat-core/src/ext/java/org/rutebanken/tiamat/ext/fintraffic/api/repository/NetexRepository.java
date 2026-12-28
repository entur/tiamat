package org.rutebanken.tiamat.ext.fintraffic.api.repository;

import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityInRecord;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityOutRecord;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiEntityType;
import org.rutebanken.tiamat.ext.fintraffic.api.model.ReadApiSearchKey;

import java.util.Collection;
import java.util.Set;
import java.util.stream.Stream;

public interface NetexRepository {
    void upsertEntities(Collection<ReadApiEntityInRecord> entityRecords);
    int markEntityDeleted(String id, String type, long version, long changed);
    void checkDatabaseConsistency();
    Stream<ReadApiEntityOutRecord> streamStopPlaces(ReadApiSearchKey searchKey, Set<ReadApiEntityType> entityTypes);
    int markAllEntitiesAsStale();
    int removeStaleEntities();
}
