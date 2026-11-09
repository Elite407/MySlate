package com.olp.controller;

import com.olp.dto.InstructorProfileResponse;
import com.olp.dto.UpdateInstructorProfileRequest;
import com.olp.entity.User;
import com.olp.exception.InvalidCredentialsException;
import com.olp.service.InstructorProfileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InstructorProfileControllerTest {

    @Mock
    private InstructorProfileService instructorProfileService;

    @InjectMocks
    private InstructorProfileController controller;

    private User currentUser;
    private Authentication authentication;
    private InstructorProfileResponse profile;

    @BeforeEach
    void setUp() {
        currentUser = new User("Dr. Chen", "chen@olp.com", "hash", "instructor");
        currentUser.setId(1);
        authentication = new UsernamePasswordAuthenticationToken(currentUser, null);
        profile = new InstructorProfileResponse(1, "Dr. Chen", "chen@olp.com", "instructor", "PhD", "Java", "Bio");
    }

    private void givenResolvedUser() {
        when(instructorProfileService.resolveUser(authentication)).thenReturn(currentUser);
    }

    @Test
    void testController_RequiresInstructorRole() {
        PreAuthorize preAuthorize = InstructorProfileController.class.getAnnotation(PreAuthorize.class);

        assertNotNull(preAuthorize);
        assertEquals("hasRole('instructor')", preAuthorize.value());
    }

    @Test
    void testGetProfile_NoQueryParams_Returns200WithProfile() {
        givenResolvedUser();
        when(instructorProfileService.getProfile(currentUser)).thenReturn(profile);

        ResponseEntity<InstructorProfileResponse> response = controller.getProfile(authentication, null, null, null);

        assertEquals(200, response.getStatusCode().value());
        assertSame(profile, response.getBody());
        assertEquals("Dr. Chen", response.getBody().getName());
    }

    @Test
    void testGetProfile_AllQueryParamsMatchingCurrentUser_Allowed() {
        givenResolvedUser();
        when(instructorProfileService.getProfile(currentUser)).thenReturn(profile);

        ResponseEntity<InstructorProfileResponse> response = controller.getProfile(authentication, 1, 1, 1);

        assertEquals(200, response.getStatusCode().value());
    }

    @Test
    void testGetProfile_IdOfAnotherUser_ThrowsAccessDenied() {
        givenResolvedUser();

        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> controller.getProfile(authentication, 99, null, null));

        assertTrue(ex.getMessage().contains("Cannot access another instructor's profile"));
        verify(instructorProfileService, never()).getProfile(any());
    }

    @Test
    void testGetProfile_InstructorIdOfAnotherUser_ThrowsAccessDenied() {
        givenResolvedUser();

        assertThrows(AccessDeniedException.class, () -> controller.getProfile(authentication, null, 99, null));
        verify(instructorProfileService, never()).getProfile(any());
    }

    @Test
    void testGetProfile_UserIdOfAnotherUser_ThrowsAccessDenied() {
        givenResolvedUser();

        assertThrows(AccessDeniedException.class, () -> controller.getProfile(authentication, null, null, 99));
        verify(instructorProfileService, never()).getProfile(any());
    }

    @Test
    void testGetProfile_OneMismatchAmongMatchingParams_ThrowsAccessDenied() {
        givenResolvedUser();

        assertThrows(AccessDeniedException.class, () -> controller.getProfile(authentication, 1, 1, 99));
        verify(instructorProfileService, never()).getProfile(any());
    }

    @Test
    void testUpdateProfile_Returns200WithUpdatedProfile() {
        givenResolvedUser();
        UpdateInstructorProfileRequest request = new UpdateInstructorProfileRequest("PhD", "Java", "Bio");
        when(instructorProfileService.updateProfile(currentUser, request)).thenReturn(profile);

        ResponseEntity<InstructorProfileResponse> response = controller.updateProfile(authentication, request);

        assertEquals(200, response.getStatusCode().value());
        assertSame(profile, response.getBody());
        verify(instructorProfileService, times(1)).updateProfile(currentUser, request);
    }

    @Test
    void testUpdateProfile_ServiceAccessDeniedPropagates() {
        givenResolvedUser();
        UpdateInstructorProfileRequest request = new UpdateInstructorProfileRequest("PhD", "Java", "Bio");
        request.setUserId(99);
        when(instructorProfileService.updateProfile(currentUser, request))
                .thenThrow(new AccessDeniedException("Cannot modify another instructor's profile"));

        assertThrows(AccessDeniedException.class, () -> controller.updateProfile(authentication, request));
    }

    @Test
    void testGetProfile_UnresolvableUserPropagatesAuthenticationFailure() {
        when(instructorProfileService.resolveUser(authentication))
                .thenThrow(new InvalidCredentialsException("User is not authenticated"));

        assertThrows(InvalidCredentialsException.class,
                () -> controller.getProfile(authentication, null, null, null));
        verify(instructorProfileService, never()).getProfile(any());
    }
}
