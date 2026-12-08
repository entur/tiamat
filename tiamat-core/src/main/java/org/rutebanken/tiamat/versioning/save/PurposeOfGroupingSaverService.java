package org.rutebanken.tiamat.versioning.save;

import org.rutebanken.tiamat.auth.AuthorizationService;
import org.rutebanken.tiamat.auth.UsernameFetcher;
import org.rutebanken.tiamat.model.PurposeOfGrouping;
import org.rutebanken.tiamat.repository.PurposeOfGroupingRepository;
import org.rutebanken.tiamat.versioning.VersionIncrementor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Arrays;

import static java.time.Instant.now;

@Service
@Transactional
public class PurposeOfGroupingSaverService {
    private static final Logger logger = LoggerFactory.getLogger(PurposeOfGroupingSaverService.class);

    private final PurposeOfGroupingRepository purposeOfGroupingRepository;
    private final AuthorizationService authorizationService;
    private final UsernameFetcher usernameFetcher;
    private final VersionIncrementor versionIncrementor;

    public PurposeOfGroupingSaverService(PurposeOfGroupingRepository purposeOfGroupingRepository,
                                         AuthorizationService authorizationService,
                                         UsernameFetcher usernameFetcher,
                                         VersionIncrementor versionIncrementor) {
        this.purposeOfGroupingRepository = purposeOfGroupingRepository;
        this.authorizationService = authorizationService;
        this.usernameFetcher = usernameFetcher;
        this.versionIncrementor = versionIncrementor;
    }

    public PurposeOfGrouping saveNewVersion(PurposeOfGrouping newVersion) {
        final PurposeOfGrouping existing = purposeOfGroupingRepository.findFirstByNetexIdOrderByVersionDesc(newVersion.getNetexId());

        authorizationService.verifyCanEditEntities(Arrays.asList(existing, newVersion));

        if (existing != null) {
            logger.trace("existing: {}", existing);
            logger.trace("new: {}", newVersion);

            newVersion.setCreated(existing.getCreated());
            newVersion.setChanged(now());
            newVersion.setVersion(existing.getVersion());

            purposeOfGroupingRepository.delete(existing);
        } else {
            newVersion.setCreated(now());
        }

        newVersion.setValidBetween(null);
        versionIncrementor.initiateOrIncrement(newVersion);
        newVersion.setChangedBy(usernameFetcher.getUserNameForAuthenticatedUser());

        return purposeOfGroupingRepository.save(newVersion);
    }
}
