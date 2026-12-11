package uk.gov.companieshouse.efs.api.events.service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import uk.gov.companieshouse.api.model.efs.events.FileConversionStatusApi;
import uk.gov.companieshouse.api.model.efs.submissions.FileConversionStatus;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionStatus;
import uk.gov.companieshouse.efs.api.email.EmailService;
import uk.gov.companieshouse.efs.api.email.exception.EmailServiceException;
import uk.gov.companieshouse.efs.api.email.model.InternalFailedConversionModel;
import uk.gov.companieshouse.efs.api.submissions.model.FileDetails;
import uk.gov.companieshouse.efs.api.submissions.model.Submission;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;
import uk.gov.companieshouse.efs.api.submissions.service.exception.FileIncorrectStateException;
import uk.gov.companieshouse.efs.api.submissions.service.exception.FileNotFoundException;
import uk.gov.companieshouse.efs.api.submissions.service.exception.SubmissionIncorrectStateException;
import uk.gov.companieshouse.efs.api.submissions.service.exception.SubmissionNotFoundException;
import uk.gov.companieshouse.efs.api.util.CurrentTimestampGenerator;
import uk.gov.companieshouse.logging.Logger;
import uk.gov.companieshouse.logging.LoggerFactory;

@Service
public class EventServiceImpl implements EventService {

    private static final Logger LOGGER = LoggerFactory.getLogger("efs-submission-api");
    private static final String SUBMISSION_NOT_FOUND_MESSAGE =
        "Could not locate submission with id: [%s]";
    private static final String FILE_NOT_FOUND_MESSAGE =
        "Could not locate file with id [%s] on submission with id: [%s]";
    private static final String SUBMISSION_INCORRECT_STATE_MESSAGE =
        "Submission status for [%s] wasn't [%s], couldn't update";
    private static final String FILE_INCORRECT_STATE_MESSAGE =
        "Status for file with id [%s] wasn't [%s] on submission with id [%s], couldn't update";

    private EmailService emailService;
    private SubmissionRepository repository;
    private CurrentTimestampGenerator currentTimestampGenerator;
    private int maxQueuedMessages;
    private DecisionEngine decisionEngine;
    private ExecutionEngine executionEngine;
    private DelayedSubmissionHandlerContext delayedSubmissionHandlerContext;

    public EventServiceImpl(final EmailService emailService,
        final SubmissionRepository repository, final CurrentTimestampGenerator currentTimestampGenerator,
        @Value("${max.queue.messages}") final int maxQueuedMessages, final DecisionEngine decisionEngine,
        final ExecutionEngine executionEngine, final DelayedSubmissionHandlerContext delayedSubmissionHandlerContext) {
        this.emailService = emailService;
        this.repository = repository;
        this.currentTimestampGenerator = currentTimestampGenerator;
        this.maxQueuedMessages = maxQueuedMessages;
        this.decisionEngine = decisionEngine;
        this.executionEngine = executionEngine;
        this.delayedSubmissionHandlerContext = delayedSubmissionHandlerContext;
    }

    @Override
    public List<Submission> findSubmissionsByStatus(SubmissionStatus status) {
        return repository.findByStatusOrderByPriority(status, maxQueuedMessages);
    }

    @Override
    public void processFiles() {
        executionEngine.execute(decisionEngine.evaluateSubmissions(this.findSubmissionsByStatus(SubmissionStatus.SUBMITTED)));
    }

    @Override
    public void updateConversionFileStatus(String submissionId, String fileId, FileConversionStatusApi fileConversionStatus) {

        Submission submission = getSubmission(submissionId, fileId);
        LocalDateTime now = currentTimestampGenerator.generateTimestamp();

        submission.getFormDetails().getFileDetailsList().stream()
                .filter(file -> fileId.equals(file.getFileId()))
                .forEach(file -> {
                    file.setConversionStatus(FileConversionStatus.valueOf(fileConversionStatus.getConversionStatus().toString()));
                    file.setConvertedFileId(fileConversionStatus.getConvertedFileId());
                    file.setNumberOfPages(fileConversionStatus.getNumberOfPages());
                    file.setLastModifiedAt(now);
                });

        Submission updatedSubmission = Submission.builder(submission).withLastModifiedAt(now).build();

        // have all files been converted or failed
        if (areAllFilesConvertedOrFailed(submission.getFormDetails().getFileDetailsList())) {

            boolean allConverted = submission.getFormDetails().getFileDetailsList().stream()
                    .allMatch(file -> file.getConversionStatus().equals(FileConversionStatus.CONVERTED));

            if (allConverted) {
                // set status to be READY_TO_SUBMIT
                updatedSubmission = Submission.builder(submission).withStatus(SubmissionStatus.READY_TO_SUBMIT).build();
            } else {
                // set status to be REJECTED_BY_DOCUMENT_CONVERTER
                updatedSubmission = Submission.builder(submission).withStatus(SubmissionStatus.REJECTED_BY_DOCUMENT_CONVERTER).build();

                try {

                    // send an internal failed document conversion email
                    InternalFailedConversionModel internalFailedConversionModel =
                            new InternalFailedConversionModel(submission,
                                    submission.getFormDetails().getFileDetailsList().stream()
                                            .filter(fileDetail -> fileDetail.getConversionStatus() == FileConversionStatus.FAILED)
                                            .map(FileDetails::getFileName).toList());
                    emailService.sendInternalFailedConversion(internalFailedConversionModel);
                } catch (EmailServiceException ex) {
                    LOGGER.errorContext(submissionId,
                            "Failed to send failed conversion email for submission",
                            null, null);
                }
            }
        }

        LOGGER.debug(String.format("Updating file [%s] in submission [%s] "
                                   + "with converted file id [%s], "
                                   + "conversion status [%s] "
                                   + "and submission status [%s]", fileId, submissionId,
            fileConversionStatus.getConvertedFileId(), fileConversionStatus.getConversionStatus(),
            submission.getStatus()));

        repository.updateSubmission(updatedSubmission);
    }

    @Override
    public void handleDelayedSubmissions(final DelayedSubmissionHandlerContext.ServiceLevel serviceLevel) {
        final LocalDateTime handledAt = currentTimestampGenerator.generateTimestamp();
        final DelayedSubmissionHandlerStrategy strategy =
            delayedSubmissionHandlerContext.getStrategy(serviceLevel);
        final List<Submission> delayedSubmissions = strategy.findDelayedSubmissions(handledAt);

        strategy.buildAndSendEmails(delayedSubmissions, handledAt);
    }

    private boolean areAllFilesConvertedOrFailed(List<FileDetails> fileDetails) {
        return fileDetails.stream().allMatch(
            file -> file.getConversionStatus().equals(FileConversionStatus.CONVERTED) || file
                .getConversionStatus().equals(FileConversionStatus.FAILED));
    }

    private Submission getSubmission(String submissionId, String fileId) {
        // get the submission
        Submission submission = repository.read(submissionId);

        Map<String, Object> debug = new HashMap<>();
        debug.put("submissionId", submissionId);
        debug.put("fileId", fileId);
        if (submission == null) {
            LOGGER.errorContext(submissionId,
                SUBMISSION_NOT_FOUND_MESSAGE.formatted(submissionId), null, debug);
            throw new SubmissionNotFoundException(SUBMISSION_NOT_FOUND_MESSAGE.formatted(submissionId));
        } else if (submission.getStatus() != SubmissionStatus.PROCESSING) {
            LOGGER.errorContext(submissionId,
                SUBMISSION_INCORRECT_STATE_MESSAGE.formatted(submissionId,
                    SubmissionStatus.PROCESSING), null, debug);
            throw new SubmissionIncorrectStateException(
                SUBMISSION_INCORRECT_STATE_MESSAGE.formatted(submissionId, SubmissionStatus.PROCESSING));
        }

        Optional<FileDetails> fileDetailsOpt = submission.getFormDetails().getFileDetailsList().stream()
                .filter(file -> fileId.equals(file.getFileId())).findFirst();

        if (fileDetailsOpt.isPresent()) {
            if (fileDetailsOpt.get().getConversionStatus() != FileConversionStatus.QUEUED) {
                LOGGER.errorContext(submissionId, FILE_INCORRECT_STATE_MESSAGE.formatted(fileId,
                    FileConversionStatus.QUEUED, submissionId), null, debug);
                throw new FileIncorrectStateException(
                    FILE_INCORRECT_STATE_MESSAGE.formatted(fileId, FileConversionStatus.QUEUED, submissionId));
            }
        } else {
            LOGGER.errorContext(submissionId, FILE_NOT_FOUND_MESSAGE.formatted(fileId,
                submissionId), null, debug);
            throw new FileNotFoundException(FILE_NOT_FOUND_MESSAGE.formatted(fileId, submissionId));
        }
        return submission;
    }
}
