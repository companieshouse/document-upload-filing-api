package uk.gov.companieshouse.efs.api.submissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.mongodb.test.autoconfigure.DataMongoTest;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.testcontainers.junit.jupiter.Testcontainers;
import uk.gov.companieshouse.efs.api.payment.controller.MongoDbTestContainerConfig;
import uk.gov.companieshouse.efs.api.submissions.model.Submission;

@DataMongoTest
@Testcontainers(disabledWithoutDocker = true)
@ContextConfiguration(classes = MongoDbTestContainerConfig.class)
class SubmissionTransactionDatabaseITest {

    @Autowired
    private MongoTemplate mongoTemplate;

    @Test
    void retainsTransactionWhenSubmissionIsStoredAndUpdated() {
        var submission = Submission.builder().withTransactionId("transaction-123").build();
        try {
            mongoTemplate.insert(submission);
            assertNotNull(submission.getId());
            var stored = mongoTemplate.findById(submission.getId(), Submission.class);
            assertNotNull(stored);
            assertEquals("transaction-123", stored.getTransactionId());

            mongoTemplate.save(Submission.builder(stored).withFeeOnSubmission("10").build());
            var updated = mongoTemplate.findById(submission.getId(), Submission.class);
            assertNotNull(updated);
            assertEquals("transaction-123", updated.getTransactionId());
        } finally {
            mongoTemplate.remove(submission);
        }
    }
}
