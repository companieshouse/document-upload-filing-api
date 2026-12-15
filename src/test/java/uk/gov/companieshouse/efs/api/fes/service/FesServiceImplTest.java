package uk.gov.companieshouse.efs.api.fes.service;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import uk.gov.companieshouse.api.model.efs.fes.FesSubmissionStatus;
import uk.gov.companieshouse.api.model.efs.submissions.SubmissionStatus;
import uk.gov.companieshouse.efs.api.email.EmailService;
import uk.gov.companieshouse.efs.api.email.exception.EmailServiceException;
import uk.gov.companieshouse.efs.api.email.model.ExternalAcceptEmailModel;
import uk.gov.companieshouse.efs.api.email.model.ExternalRejectEmailModel;
import uk.gov.companieshouse.efs.api.submissions.model.FormDetails;
import uk.gov.companieshouse.efs.api.submissions.model.Submission;
import uk.gov.companieshouse.efs.api.submissions.repository.SubmissionRepository;
import uk.gov.companieshouse.efs.api.submissions.service.SubmissionService;
import uk.gov.companieshouse.efs.api.submissions.service.exception.SubmissionIncorrectStateException;
import uk.gov.companieshouse.efs.api.submissions.service.exception.SubmissionNotFoundException;

@ExtendWith(MockitoExtension.class)
class FesServiceImplTest {

    private FesService fesService;

    @Mock
    private Submission submission;

    @Captor
    private ArgumentCaptor<ExternalAcceptEmailModel> acceptEmailCaptor;

    @Captor
    private ArgumentCaptor<ExternalRejectEmailModel> rejectEmailCaptor;

    @Mock
    private SubmissionService submissionService;

    @Mock
    private EmailService emailService;

    @Mock
    private SubmissionRepository repository;

    @Mock
    private FormDetails formDetails;

    private static final String BARCODE = "123";

    @BeforeEach
    void setUp() {
        fesService = new FesServiceImpl(repository, emailService, submissionService);
    }

    @Test
    void testUpdateSubmissionStatusByBarcodeEmailAcceptedSuccess(){
        //given
        when(repository.readByBarcode(BARCODE)).thenReturn(submission);
        when(submission.getStatus()).thenReturn(SubmissionStatus.SENT_TO_FES);

        //when
        fesService.updateSubmissionStatusByBarcode(BARCODE, FesSubmissionStatus.ACCEPTED);

        //then
        verify(repository).readByBarcode(BARCODE);
        verify(emailService).sendExternalAccept(acceptEmailCaptor.capture());
        Submission expected = acceptEmailCaptor.getValue().getSubmission();
        assertThat(expected.getStatus(), is(equalTo(SubmissionStatus.ACCEPTED)));
        assertThat(expected.getChipsRejectReasons(), is(empty()));
        verify(submissionService).updateSubmission(expected);
    }

    @Test
    void testUpdateSubmissionStatusByBarcodeRejectedSuccess(){
        //given
        when(repository.readByBarcode(BARCODE)).thenReturn(submission);
        when(submission.getStatus()).thenReturn(SubmissionStatus.SENT_TO_FES);

        //when
        fesService.updateSubmissionStatusByBarcode(BARCODE, FesSubmissionStatus.REJECTED);

        //then
        verify(repository).readByBarcode(BARCODE);
        verify(emailService).sendExternalReject(rejectEmailCaptor.capture());
        Submission expected = rejectEmailCaptor.getValue().submission();
        assertThat(expected.getStatus(), is(equalTo(SubmissionStatus.REJECTED)));
        assertThat(expected.getChipsRejectReasons(), is(empty()));
        verify(submissionService).updateSubmission(expected);
    }

    @Test
    void testUpdateSubmissionStatusByBarcodeRejectedEmailException(){
        //given
        when(submission.getFormDetails()).thenReturn(formDetails);
        when(formDetails.getBarcode()).thenReturn("123");
        when(repository.readByBarcode(BARCODE)).thenReturn(submission);
        when(submission.getStatus()).thenReturn(SubmissionStatus.SENT_TO_FES);
        doThrow(new EmailServiceException("")).when(emailService).sendExternalReject(any());

        //when
        fesService.updateSubmissionStatusByBarcode(BARCODE, FesSubmissionStatus.REJECTED);

        //then
        verify(emailService).sendExternalReject(rejectEmailCaptor.capture());
        Submission expected = rejectEmailCaptor.getValue().submission();
        assertThat(expected.getStatus(), is(equalTo(SubmissionStatus.REJECTED)));
        assertThat(expected.getChipsRejectReasons(), is(empty()));
        verify(submissionService).updateSubmission(expected);
    }

    @Test
    void testUpdateSubmissionStatusByBarcodeInvalidSubmissionState(){
        //given
        when(repository.readByBarcode(BARCODE)).thenReturn(submission);
        when(submission.getStatus()).thenReturn(SubmissionStatus.OPEN);

        //when
        Executable actual = () -> fesService.updateSubmissionStatusByBarcode(BARCODE, FesSubmissionStatus.REJECTED);

        //then
        SubmissionIncorrectStateException ex =
                assertThrows(SubmissionIncorrectStateException.class, actual);
        assertEquals("Submission [%s] has invalid status: [%s]".formatted(null, SubmissionStatus.OPEN), ex.getMessage());
        verifyNoInteractions(emailService);
        verifyNoInteractions(submissionService);
    }

    @Test
    void testUpdateSubmissionStatusByBarcodeNullSubmissionState(){
        //given
        when(repository.readByBarcode(BARCODE)).thenReturn(null);

        //when
        Executable actual = () -> fesService.updateSubmissionStatusByBarcode(BARCODE, FesSubmissionStatus.REJECTED);

        //then
        SubmissionNotFoundException ex =
                assertThrows(SubmissionNotFoundException.class, actual);
        assertEquals("Submission not found for barcode [%s]".formatted(BARCODE), ex.getMessage());
        verifyNoInteractions(emailService);
        verifyNoInteractions(submissionService);
    }
}