package uk.gov.companieshouse.efs.api.events.service;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.companieshouse.api.model.efs.events.FileConversionResultStatusApi;
import uk.gov.companieshouse.api.model.efs.events.FileConversionStatusApi;
import uk.gov.companieshouse.api.model.efs.submissions.FileConversionStatus;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionStatus;
import uk.gov.companieshouse.efs.api.email.EmailService;
import uk.gov.companieshouse.efs.api.email.exception.EmailServiceException;
import uk.gov.companieshouse.efs.api.email.model.InternalFailedConversionModel;
import uk.gov.companieshouse.efs.api.events.service.model.Decision;
import uk.gov.companieshouse.efs.api.events.service.model.DecisionResult;
import uk.gov.companieshouse.efs.api.submissions.model.FileDetails;
import uk.gov.companieshouse.efs.api.submissions.model.FormDetails;
import uk.gov.companieshouse.efs.api.submissions.model.Submission;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;
import uk.gov.companieshouse.efs.api.submissions.service.exception.FileIncorrectStateException;
import uk.gov.companieshouse.efs.api.submissions.service.exception.FileNotFoundException;
import uk.gov.companieshouse.efs.api.submissions.service.exception.SubmissionIncorrectStateException;
import uk.gov.companieshouse.efs.api.submissions.service.exception.SubmissionNotFoundException;
import uk.gov.companieshouse.efs.api.util.CurrentTimestampGenerator;

@ExtendWith(MockitoExtension.class)
class EventServiceImplTest {

    private static final int NUMBER_OF_PAGES = 100;
    private static final LocalDateTime NOW = LocalDateTime.now();

    private EventServiceImpl eventService;

    @Mock
    private SubmissionRepository repository;

    @Mock
    private Decision decision;

    @Mock
    private Submission submission;

    @Mock
    private FormDetails formDetails;

    @Mock
    private FileDetails fileDetails;

    @Mock
    private EmailService emailService;

    @Mock
    private CurrentTimestampGenerator currentTimestampGenerator;

    @Mock
    private DecisionEngine decisionEngine;

    @Mock
    private ExecutionEngine executionEngine;

    @Mock
    private DelayedSubmissionHandlerContext delayedSubmissionHandlerContext;

    @Mock
    private DelayedSubmissionHandlerStrategy standaryStrategy;

    @Mock
    private DelayedSubmissionHandlerStrategy sameDayStrategy;

    @BeforeEach
    void setUp() {
        eventService =
            new EventServiceImpl(emailService, repository, currentTimestampGenerator, 50,
                decisionEngine, executionEngine, delayedSubmissionHandlerContext);
    }

    @Test
    void testEventServiceReturnsSubmittedSubmissionsFromRepository() {
        //given
        List<Submission> expectedSubmissions = Collections.singletonList(submission);
        when(repository.findByStatusOrderByPriority(SubmissionStatus.SUBMITTED, 50)).thenReturn(expectedSubmissions);

        //when
        List<Submission> actual = eventService.findSubmissionsByStatus(SubmissionStatus.SUBMITTED);

        //then
        assertThat(actual, is(expectedSubmissions));
    }

    @Test
    void testUpdateFileConversionStatusLastFileConverted() {
        //given
        FileDetails details = FileDetails.builder()
                .withFileId("abc")
                .withConversionStatus(FileConversionStatus.QUEUED)
                .build();
        when(repository.read(anyString())).thenReturn(submission);
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        when(submission.getFormDetails()).thenReturn(FormDetails.builder()
                .withFileDetailsList(Collections.singletonList(details)).build());
        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi("999",
                FileConversionResultStatusApi.CONVERTED, NUMBER_OF_PAGES);

        //when
        eventService.updateConversionFileStatus("123", "abc", fileConversionStatusApi);

        //then
        assertEquals(FileConversionStatus.CONVERTED, details.getConversionStatus());
        assertEquals(NUMBER_OF_PAGES, details.getNumberOfPages());
        assertEquals("999", details.getConvertedFileId());
        verify(repository).updateSubmission(argThat(s->s.getStatus().equals(SubmissionStatus.READY_TO_SUBMIT)));
        verify(currentTimestampGenerator).generateTimestamp();
        verifyNoInteractions(emailService);
    }

    @Test
    void testUpdateFileConversionStatusFilesPending() {
        //given
        FileDetails details = FileDetails.builder()
                .withFileId("abc")
                .withConversionStatus(FileConversionStatus.QUEUED)
                .build();
        FileDetails otherDetails = FileDetails.builder()
                .withFileId("abd")
                .withConversionStatus(FileConversionStatus.QUEUED)
                .build();
        when(repository.read(anyString())).thenReturn(submission);
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        when(submission.getFormDetails()).thenReturn(FormDetails.builder()
                .withFileDetailsList(Arrays.asList(details, otherDetails)).build());
        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi("999",
                FileConversionResultStatusApi.CONVERTED, NUMBER_OF_PAGES);

        //when
        eventService.updateConversionFileStatus("123", "abd", fileConversionStatusApi);

        //then
        assertEquals(FileConversionStatus.CONVERTED, otherDetails.getConversionStatus());
        assertEquals(NUMBER_OF_PAGES, otherDetails.getNumberOfPages());
        assertEquals("999", otherDetails.getConvertedFileId());
        verify(repository).updateSubmission(argThat(s->s.getStatus().equals(SubmissionStatus.PROCESSING)));
        verify(currentTimestampGenerator).generateTimestamp();
        verifyNoInteractions(emailService);
    }

    @Test
    void testUpdateFileConversionStatusLastFileConvertedHasFailed() {
        //given
        FileDetails details = FileDetails.builder()
                .withFileId("abc")
                .withConversionStatus(FileConversionStatus.QUEUED)
                .build();
        when(repository.read(anyString())).thenReturn(submission);
        when(submission.getFormDetails()).thenReturn(FormDetails.builder()
                .withFileDetailsList(Collections.singletonList(details)).build());
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi(null, FileConversionResultStatusApi.FAILED,
                null);

        //when
        eventService.updateConversionFileStatus("123", "abc", fileConversionStatusApi);

        //then
        assertEquals(FileConversionStatus.FAILED, details.getConversionStatus());
        assertNull(details.getConvertedFileId());
        assertNull(details.getNumberOfPages());
        verify(repository).updateSubmission(argThat(s->s.getStatus().equals(SubmissionStatus.REJECTED_BY_DOCUMENT_CONVERTER)));
        verify(emailService).sendInternalFailedConversion(any(InternalFailedConversionModel.class));
        verify(currentTimestampGenerator).generateTimestamp();
    }

    @Test
    void testUpdateFileConversionStatusLastFileConvertedHasFailedFirstFileConverted() {
        //given
        FileDetails details = FileDetails.builder()
                .withFileId("abc")
                .withConversionStatus(FileConversionStatus.CONVERTED)
                .build();
        FileDetails otherDetails = FileDetails.builder()
                .withFileId("abd")
                .withConversionStatus(FileConversionStatus.QUEUED)
                .build();
        when(repository.read(anyString())).thenReturn(submission);
        when(submission.getFormDetails()).thenReturn(FormDetails.builder()
                .withFileDetailsList(Arrays.asList(details, otherDetails)).build());
        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi(null, FileConversionResultStatusApi.FAILED,
                null);

        //when
        eventService.updateConversionFileStatus("123", "abd", fileConversionStatusApi);

        //then
        assertEquals(FileConversionStatus.FAILED, otherDetails.getConversionStatus());
        assertNull(details.getNumberOfPages());
        assertNull(details.getConvertedFileId());
        verify(repository).updateSubmission(argThat(s->s.getStatus().equals(SubmissionStatus.REJECTED_BY_DOCUMENT_CONVERTER)));
        verify(emailService).sendInternalFailedConversion(any(InternalFailedConversionModel.class));
        verify(currentTimestampGenerator).generateTimestamp();
    }

    @Test
    void testUpdateFileConversionStatusLastFileConvertedHasFailedAllFilesQueued() {
        //given
        FileDetails details = FileDetails.builder()
                .withFileId("abc")
                .withConversionStatus(FileConversionStatus.QUEUED)
                .build();
        FileDetails otherDetails = FileDetails.builder()
                .withFileId("abd")
                .withConversionStatus(FileConversionStatus.QUEUED)
                .build();
        when(repository.read(anyString())).thenReturn(submission);
        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        when(submission.getFormDetails()).thenReturn(FormDetails.builder()
                .withFileDetailsList(Arrays.asList(details, otherDetails)).build());
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi(null, FileConversionResultStatusApi.FAILED,
                null);

        //when
        eventService.updateConversionFileStatus("123", "abd", fileConversionStatusApi);

        //then
        assertEquals(FileConversionStatus.FAILED, otherDetails.getConversionStatus());
        assertNull(details.getNumberOfPages());
        assertNull(details.getConvertedFileId());
        verify(repository).updateSubmission(argThat(s->s.getStatus().equals(SubmissionStatus.PROCESSING)));
        verifyNoInteractions(emailService);
        verify(currentTimestampGenerator).generateTimestamp();
    }

    @Test
    void testUpdateFileConversionStatusLastFileConvertedHasFailedAndEmailServiceThrowsException() {
        // given
        FileDetails details = FileDetails.builder().withFileId("abc").withConversionStatus(FileConversionStatus.QUEUED)
                .build();

        when(repository.read(anyString())).thenReturn(submission);
        when(submission.getFormDetails())
                .thenReturn(FormDetails.builder().withFileDetailsList(Collections.singletonList(details)).build());
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi(null,
                FileConversionResultStatusApi.FAILED, null);
        doThrow(EmailServiceException.class).when(emailService).sendInternalFailedConversion(any());

        // when
        eventService.updateConversionFileStatus("123", "abc", fileConversionStatusApi);

        // then
        assertEquals(FileConversionStatus.FAILED, details.getConversionStatus());
        assertNull(details.getNumberOfPages());
        assertNull(details.getConvertedFileId());
        verify(repository).updateSubmission(argThat(s->s.getStatus().equals(SubmissionStatus.REJECTED_BY_DOCUMENT_CONVERTER)));
        verify(emailService).sendInternalFailedConversion(any(InternalFailedConversionModel.class));
        verify(currentTimestampGenerator).generateTimestamp();
    }

    @Test
    void testUpdateFileConversionStatusThrowsSubmissionNotFoundException() {
        // given
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi("999",
                FileConversionResultStatusApi.CONVERTED, NUMBER_OF_PAGES);

        when(repository.read("123")).thenReturn(null);
        // when
        Executable actual = () -> eventService.updateConversionFileStatus("123", "abc", fileConversionStatusApi);

        // then
        SubmissionNotFoundException ex = assertThrows(SubmissionNotFoundException.class, actual);
        assertEquals("Could not locate submission with id: [123]", ex.getMessage());
        verify(repository).read("123");
    }

    @Test
    void testUpdateFileConversionStatusThrowsSubmissionIncorrectStateException() {
        // given
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi("999",
                FileConversionResultStatusApi.CONVERTED, NUMBER_OF_PAGES);

        when(submission.getStatus()).thenReturn(SubmissionStatus.SUBMITTED);
        when(repository.read("123")).thenReturn(submission);
        // when
        Executable actual = () -> eventService.updateConversionFileStatus("123", "abc", fileConversionStatusApi);

        // then
        SubmissionIncorrectStateException ex = assertThrows(SubmissionIncorrectStateException.class, actual);
        assertEquals("Submission status for [123] wasn't [PROCESSING], couldn't update", ex.getMessage());
        verify(repository).read("123");
    }

    @Test
    void testUpdateFileConversionStatusThrowsFileNotFoundException() {
        // given
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi("999",
                FileConversionResultStatusApi.CONVERTED, NUMBER_OF_PAGES);

        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        when(submission.getFormDetails()).thenReturn(formDetails);
        when(formDetails.getFileDetailsList()).thenReturn(Collections.singletonList(
                FileDetails.builder().withFileId("bcd").withConversionStatus(FileConversionStatus.QUEUED).build()));
        when(repository.read("123")).thenReturn(submission);
        // when
        Executable actual = () -> eventService.updateConversionFileStatus("123", "abc", fileConversionStatusApi);

        // then
        FileNotFoundException ex = assertThrows(FileNotFoundException.class, actual);
        assertEquals("Could not locate file with id [abc] on submission with id: [123]", ex.getMessage());
        verify(repository).read("123");
    }

    @Test
    void testUpdateFileConversionStatusThrowsFileIncorrectStateException() {
        // given
        FileConversionStatusApi fileConversionStatusApi = new FileConversionStatusApi("999",
                FileConversionResultStatusApi.CONVERTED, NUMBER_OF_PAGES);

        when(submission.getStatus()).thenReturn(SubmissionStatus.PROCESSING);
        when(submission.getFormDetails()).thenReturn(formDetails);
        when(formDetails.getFileDetailsList()).thenReturn(Collections.singletonList(
                FileDetails.builder().withFileId("abc").withConversionStatus(FileConversionStatus.WAITING).build()));
        when(repository.read("123")).thenReturn(submission);
        // when
        Executable actual = () -> eventService.updateConversionFileStatus("123", "abc", fileConversionStatusApi);

        // then
        FileIncorrectStateException ex = assertThrows(FileIncorrectStateException.class, actual);
        assertEquals("Status for file with id [abc] wasn't [QUEUED] on submission with id [123], couldn't update",
                ex.getMessage());
        verify(repository).read("123");
    }

    @Test
    void testProcessSubmissions() {
        //given
        when(repository.findByStatusOrderByPriority(any(), anyInt())).thenReturn(Collections.singletonList(submission));
        when(decisionEngine.evaluateSubmissions(any())).thenReturn(Collections.singletonMap(DecisionResult.FES_ENABLED, Collections.singletonList(decision)));

        //when
        eventService.processFiles();

        //then
        verify(repository).findByStatusOrderByPriority(SubmissionStatus.SUBMITTED, 50);
        verify(decisionEngine).evaluateSubmissions(Collections.singletonList(submission));
        verify(executionEngine).execute(Collections.singletonMap(DecisionResult.FES_ENABLED, Collections.singletonList(decision)));
    }

    @Test
    void handleDelayedStandardSubmissions() {
        // given
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        when(delayedSubmissionHandlerContext.getStrategy(
            DelayedSubmissionHandlerContext.ServiceLevel.STANDARD)).thenReturn(standaryStrategy);

        // when
        eventService.handleDelayedSubmissions(DelayedSubmissionHandlerContext.ServiceLevel.STANDARD);

        verify(standaryStrategy).buildAndSendEmails(Collections.emptyList(), NOW);
        verifyNoInteractions(sameDayStrategy);
    }

    @Test
    void handleDelayedSameDaySubmissions() {
        // given
        when(currentTimestampGenerator.generateTimestamp()).thenReturn(NOW);
        when(delayedSubmissionHandlerContext.getStrategy(
            DelayedSubmissionHandlerContext.ServiceLevel.SAMEDAY)).thenReturn(sameDayStrategy);

        // when
        eventService.handleDelayedSubmissions(DelayedSubmissionHandlerContext.ServiceLevel.SAMEDAY);
        
        verify(sameDayStrategy).findDelayedSubmissions(NOW);
        verify(sameDayStrategy).buildAndSendEmails(Collections.emptyList(), NOW);
        verifyNoInteractions(standaryStrategy);
    }

}
