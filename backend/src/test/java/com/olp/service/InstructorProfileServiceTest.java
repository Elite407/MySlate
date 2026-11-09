package com.olp.service;

import com.olp.dto.InstructorProfileResponse;
import com.olp.dto.UpdateInstructorProfileRequest;
import com.olp.entity.InstructorProfile;
import com.olp.entity.User;
import com.olp.exception.InvalidCredentialsException;
import com.olp.repository.InstructorProfileRepository;
import com.olp.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InstructorProfileServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private InstructorProfileRepository instructorProfileRepository;

    @InjectMocks
    private InstructorProfileService service;

    private User instructor(Integer id, String name) {
        User user = new User(name, "chen" + id + "@olp.com", "hash", "instructor");
        user.setId(id);
        return user;
    }

    private User student(Integer id) {
        User user = new User("Sam Student", "sam" + id + "@olp.com", "hash", "student");
        user.setId(id);
        return user;
    }

    private void stubProfileSaveReturnsArgument() {
        when(instructorProfileRepository.save(any(InstructorProfile.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    // ===== resolveUser =====

    @Test
    void testResolveUser_NullAuthentication_Throws() {
        assertThrows(InvalidCredentialsException.class, () -> service.resolveUser(null));
    }

    @Test
    void testResolveUser_NullPrincipal_Throws() {
        Authentication auth = mock(Authentication.class);

        assertThrows(InvalidCredentialsException.class, () -> service.resolveUser(auth));
    }

    @Test
    void testResolveUser_UserPrincipal_ReturnedDirectly() {
        User user = instructor(1, "Dr. Chen");

        assertSame(user, service.resolveUser(new UsernamePasswordAuthenticationToken(user, null)));
        verifyNoInteractions(userRepository);
    }

    @Test
    void testResolveUser_EmailPrincipal_FoundByEmail() {
        User user = instructor(1, "Dr. Chen");
        when(userRepository.findByEmail("chen1@olp.com")).thenReturn(Optional.of(user));

        assertSame(user, service.resolveUser(new UsernamePasswordAuthenticationToken("chen1@olp.com", null)));
    }

    @Test
    void testResolveUser_EmailPrincipalNotFound_Throws() {
        when(userRepository.findByEmail("ghost@olp.com")).thenReturn(Optional.empty());

        InvalidCredentialsException ex = assertThrows(InvalidCredentialsException.class,
                () -> service.resolveUser(new UsernamePasswordAuthenticationToken("ghost@olp.com", null)));

        assertTrue(ex.getMessage().contains("User not found"));
    }

    // ===== getProfile =====

    @Test
    void testGetProfile_NullUser_Throws() {
        assertThrows(InvalidCredentialsException.class, () -> service.getProfile(null));
    }

    @Test
    void testGetProfile_NonInstructor_ThrowsAccessDenied() {
        AccessDeniedException ex = assertThrows(AccessDeniedException.class, () -> service.getProfile(student(2)));

        assertTrue(ex.getMessage().contains("only instructors can access instructor profiles"));
        verifyNoInteractions(userRepository, instructorProfileRepository);
    }

    @Test
    void testGetProfile_WithExistingProfile_ReturnsDatabaseUserAndProfileFields() {
        User sessionUser = instructor(1, "Stale Name");
        User dbUser = instructor(1, "Fresh Name");
        when(userRepository.findById(1)).thenReturn(Optional.of(dbUser));
        when(instructorProfileRepository.findByInstructorId(1))
                .thenReturn(Optional.of(new InstructorProfile(dbUser, "PhD CS", "Java, Spring", "Teacher for 10 years")));

        InstructorProfileResponse response = service.getProfile(sessionUser);

        assertEquals(1, response.getId());
        assertEquals("Fresh Name", response.getName());
        assertEquals("chen1@olp.com", response.getEmail());
        assertEquals("instructor", response.getRole());
        assertEquals("PhD CS", response.getQualifications());
        assertEquals("Java, Spring", response.getExpertiseAreas());
        assertEquals("Teacher for 10 years", response.getBio());
    }

    @Test
    void testGetProfile_NoProfileRow_ReturnsNullProfileFields() {
        User user = instructor(1, "Dr. Chen");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());

        InstructorProfileResponse response = service.getProfile(user);

        assertEquals("Dr. Chen", response.getName());
        assertNull(response.getQualifications());
        assertNull(response.getExpertiseAreas());
        assertNull(response.getBio());
    }

    @Test
    void testGetProfile_UserMissingFromRepository_FallsBackToSessionUser() {
        User sessionUser = instructor(1, "Session Name");
        when(userRepository.findById(1)).thenReturn(Optional.empty());
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());

        InstructorProfileResponse response = service.getProfile(sessionUser);

        assertEquals("Session Name", response.getName());
        assertEquals("chen1@olp.com", response.getEmail());
    }

    @Test
    void testGetProfile_RoleCheckIsCaseInsensitive() {
        User user = instructor(1, "Dr. Chen");
        user.setRole("Instructor");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());

        assertDoesNotThrow(() -> service.getProfile(user));
    }

    // ===== updateProfile =====

    @Test
    void testUpdateProfile_NullUser_Throws() {
        assertThrows(InvalidCredentialsException.class,
                () -> service.updateProfile(null, new UpdateInstructorProfileRequest("Q", "E", "B")));
    }

    @Test
    void testUpdateProfile_NonInstructor_ThrowsAccessDenied() {
        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> service.updateProfile(student(2), new UpdateInstructorProfileRequest("Q", "E", "B")));

        assertTrue(ex.getMessage().contains("only instructors can update instructor profiles"));
        verifyNoInteractions(userRepository, instructorProfileRepository);
    }

    @Test
    void testUpdateProfile_BodyIdMismatch_ThrowsAccessDenied() {
        UpdateInstructorProfileRequest request = new UpdateInstructorProfileRequest("Q", "E", "B");
        request.setId(99);

        AccessDeniedException ex = assertThrows(AccessDeniedException.class,
                () -> service.updateProfile(instructor(1, "Dr. Chen"), request));

        assertTrue(ex.getMessage().contains("another instructor's profile"));
        verifyNoInteractions(userRepository, instructorProfileRepository);
    }

    @Test
    void testUpdateProfile_BodyInstructorIdMismatch_ThrowsAccessDenied() {
        UpdateInstructorProfileRequest request = new UpdateInstructorProfileRequest("Q", "E", "B");
        request.setInstructorId(99);

        assertThrows(AccessDeniedException.class, () -> service.updateProfile(instructor(1, "Dr. Chen"), request));
        verifyNoInteractions(userRepository, instructorProfileRepository);
    }

    @Test
    void testUpdateProfile_BodyUserIdMismatch_ThrowsAccessDenied() {
        UpdateInstructorProfileRequest request = new UpdateInstructorProfileRequest("Q", "E", "B");
        request.setUserId(99);

        assertThrows(AccessDeniedException.class, () -> service.updateProfile(instructor(1, "Dr. Chen"), request));
        verifyNoInteractions(userRepository, instructorProfileRepository);
    }

    @Test
    void testUpdateProfile_MatchingBodyIds_AreAllowed() {
        User user = instructor(1, "Dr. Chen");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());
        stubProfileSaveReturnsArgument();
        UpdateInstructorProfileRequest request = new UpdateInstructorProfileRequest("Q", "E", "B");
        request.setId(1);
        request.setInstructorId(1);
        request.setUserId(1);

        InstructorProfileResponse response = service.updateProfile(user, request);

        assertEquals("Q", response.getQualifications());
    }

    @Test
    void testUpdateProfile_UserNotInRepository_Throws() {
        when(userRepository.findById(1)).thenReturn(Optional.empty());

        InvalidCredentialsException ex = assertThrows(InvalidCredentialsException.class,
                () -> service.updateProfile(instructor(1, "Dr. Chen"), new UpdateInstructorProfileRequest("Q", "E", "B")));

        assertTrue(ex.getMessage().contains("User not found"));
        verifyNoInteractions(instructorProfileRepository);
    }

    @Test
    void testUpdateProfile_BlankName_ThrowsAndDoesNotSave() {
        User user = instructor(1, "Dr. Chen");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.updateProfile(user, new UpdateInstructorProfileRequest("   ", "Q", "E", "B")));

        assertTrue(ex.getMessage().contains("Name cannot be empty"));
        verify(userRepository, never()).save(any());
        verifyNoInteractions(instructorProfileRepository);
    }

    @Test
    void testUpdateProfile_NewName_IsTrimmedAndUserSaved() {
        User user = instructor(1, "Dr. Chen");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());
        stubProfileSaveReturnsArgument();

        InstructorProfileResponse response = service.updateProfile(user,
                new UpdateInstructorProfileRequest("  Prof. Chen  ", "Q", "E", "B"));

        assertEquals("Prof. Chen", user.getName());
        assertEquals("Prof. Chen", response.getName());
        verify(userRepository, times(1)).save(user);
    }

    @Test
    void testUpdateProfile_NullName_DoesNotSaveUser() {
        User user = instructor(1, "Dr. Chen");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());
        stubProfileSaveReturnsArgument();

        InstructorProfileResponse response = service.updateProfile(user, new UpdateInstructorProfileRequest("Q", "E", "B"));

        assertEquals("Dr. Chen", response.getName());
        verify(userRepository, never()).save(any());
    }

    @Test
    void testUpdateProfile_NoExistingProfile_CreatesNewOneLinkedToUser() {
        User user = instructor(1, "Dr. Chen");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());
        stubProfileSaveReturnsArgument();

        InstructorProfileResponse response = service.updateProfile(user,
                new UpdateInstructorProfileRequest("PhD", "Java", "Bio text"));

        ArgumentCaptor<InstructorProfile> captor = ArgumentCaptor.forClass(InstructorProfile.class);
        verify(instructorProfileRepository, times(1)).save(captor.capture());
        InstructorProfile saved = captor.getValue();
        assertSame(user, saved.getInstructor());
        assertEquals("PhD", saved.getQualifications());
        assertEquals("Java", saved.getExpertiseAreas());
        assertEquals("Bio text", saved.getBio());
        assertEquals(1, response.getId());
        assertEquals("PhD", response.getQualifications());
        assertEquals("instructor", response.getRole());
    }

    @Test
    void testUpdateProfile_ExistingProfile_NullFieldsAreLeftUnchanged() {
        User user = instructor(1, "Dr. Chen");
        InstructorProfile existing = new InstructorProfile(user, "Old Q", "Old E", "Old Bio");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.of(existing));
        stubProfileSaveReturnsArgument();

        InstructorProfileResponse response = service.updateProfile(user,
                new UpdateInstructorProfileRequest(null, null, "New Bio"));

        assertEquals("Old Q", existing.getQualifications());
        assertEquals("Old E", existing.getExpertiseAreas());
        assertEquals("New Bio", existing.getBio());
        assertEquals("Old Q", response.getQualifications());
        assertEquals("New Bio", response.getBio());
        verify(instructorProfileRepository).save(existing);
    }

    @Test
    void testUpdateProfile_BlankProfileFields_OverwriteExistingValues() {
        User user = instructor(1, "Dr. Chen");
        InstructorProfile existing = new InstructorProfile(user, "Old Q", "Old E", "Old Bio");
        when(userRepository.findById(1)).thenReturn(Optional.of(user));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.of(existing));
        stubProfileSaveReturnsArgument();

        service.updateProfile(user, new UpdateInstructorProfileRequest("", "", ""));

        assertEquals("", existing.getQualifications());
        assertEquals("", existing.getExpertiseAreas());
        assertEquals("", existing.getBio());
    }

    @Test
    void testUpdateProfile_ResponseUsesDatabaseUserNotSessionUser() {
        User sessionUser = instructor(1, "Session Name");
        User dbUser = instructor(1, "Database Name");
        when(userRepository.findById(1)).thenReturn(Optional.of(dbUser));
        when(instructorProfileRepository.findByInstructorId(1)).thenReturn(Optional.empty());
        stubProfileSaveReturnsArgument();

        InstructorProfileResponse response = service.updateProfile(sessionUser,
                new UpdateInstructorProfileRequest("Q", "E", "B"));

        assertEquals("Database Name", response.getName());
        ArgumentCaptor<InstructorProfile> captor = ArgumentCaptor.forClass(InstructorProfile.class);
        verify(instructorProfileRepository).save(captor.capture());
        assertSame(dbUser, captor.getValue().getInstructor());
    }
}
