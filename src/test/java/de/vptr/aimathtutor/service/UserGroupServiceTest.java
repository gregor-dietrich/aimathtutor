package de.vptr.aimathtutor.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import java.util.UUID;
import java.util.stream.Stream;

import jakarta.inject.Inject;
import jakarta.persistence.PersistenceException;
import jakarta.transaction.Transactional;
import jakarta.validation.ValidationException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.Mockito;

import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.UserGroupDto;
import de.vptr.aimathtutor.dto.UserGroupViewDto;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.UserGroupMetaRepository;
import de.vptr.aimathtutor.repository.UserGroupRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import io.quarkus.test.InjectMock;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.mockito.InjectSpy;

@QuarkusTest
class UserGroupServiceTest {

    // The mocked PermissionService accepts any credentials; the service's own checks are tested with it
    private static final SessionCredentials CREDENTIALS =
            new SessionCredentials("admin-public-id", "stamp", "session-key");

    @Inject
    private UserGroupService userGroupService;

    @Inject
    private UserGroupRepository userGroupRepository;

    @InjectSpy
    private UserGroupMetaRepository userGroupMetaRepository;

    @Inject
    private UserRepository userRepository;

    @InjectMock
    private PermissionService permissionService;

    @BeforeEach
    void setUpPermissionService() {
        Mockito.doNothing().when(this.permissionService).requireUserGroupAdd();
        Mockito.doNothing().when(this.permissionService).requireUserGroupEdit();
        Mockito.doNothing().when(this.permissionService).requireUserGroupDelete();
    }

    private UserGroupDto buildDto() {
        final var dto = new UserGroupDto();
        dto.name = "group_" + UUID.randomUUID().toString().substring(0, 8);
        return dto;
    }

    @Test
    @DisplayName("Should throw ValidationException when creating group with null name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingGroupWithNullName() {
        final UserGroupDto groupDto = new UserGroupDto();
        groupDto.name = null;

        assertThrows(ValidationException.class, () -> {
            this.userGroupService.createGroup(groupDto);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating group with empty name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingGroupWithEmptyName() {
        final UserGroupDto groupDto = new UserGroupDto();
        groupDto.name = "";

        assertThrows(ValidationException.class, () -> {
            this.userGroupService.createGroup(groupDto);
        });
    }

    @Test
    @DisplayName("Should throw ValidationException when creating group with whitespace name")
    @Transactional
    void shouldThrowValidationExceptionWhenCreatingGroupWithWhitespaceName() {
        final UserGroupDto groupDto = new UserGroupDto();
        groupDto.name = "   ";

        assertThrows(ValidationException.class, () -> {
            this.userGroupService.createGroup(groupDto);
        });
    }

    @Test
    @DisplayName("Should create group with valid name")
    @TestTransaction
    void shouldCreateGroupWithValidName() {
        final UserGroupDto dto = this.buildDto();

        final UserGroupViewDto created = this.userGroupService.createGroup(dto);

        assertNotNull(created);
        assertNotNull(created.publicId);
        assertEquals(dto.name, created.name);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should add user to group and list them")
    @TestTransaction
    void shouldAddUserToGroupAndListMembership() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");

        this.userGroupService.addUserToGroup(student.publicId, group.publicId);

        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElseThrow();
        final var members = this.userGroupService.getUsersInGroup(CREDENTIALS, group.publicId);
        assertEquals(1, members.size());
        assertEquals("student1", members.get(0).username);
        verify(this.permissionService).requireAdminView(CREDENTIALS);
        assertTrue(this.userGroupMetaRepository.isUserInGroup(student.id, groupEntity.id));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should remove user from group")
    @TestTransaction
    void shouldRemoveUserFromGroup() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        this.userGroupService.addUserToGroup(student.publicId, group.publicId);

        final boolean removed = this.userGroupService.removeUserFromGroup(student.publicId, group.publicId);

        assertTrue(removed);
        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElseThrow();
        assertFalse(this.userGroupMetaRepository.isUserInGroup(student.id, groupEntity.id));
    }

    @Test
    @DisplayName("Should refuse an unknown group")
    @TestTransaction
    void shouldRefuseUnknownGroup() {
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.getUsersInGroup(CREDENTIALS, "00000000000000000000000000"));
        assertEquals("Group not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getUsersInGroup propagates the administration-view refusal")
    @TestTransaction
    void shouldRefuseMembersWithoutAdminView() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        Mockito.doThrow(new PermissionDeniedException("view the administration")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(PermissionDeniedException.class,
                () -> this.userGroupService.getUsersInGroup(CREDENTIALS, group.publicId));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("Should delete group by id")
    @TestTransaction
    void shouldDeleteGroup() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());

        final boolean deleted = this.userGroupService.deleteGroup(group.publicId);
        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElse(null);

        assertTrue(deleted);
        assertNull(groupEntity);
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("updateGroup replaces group name")
    @TestTransaction
    void testUpdateGroup_replacesName() {
        final UserGroupViewDto created = this.userGroupService.createGroup(this.buildDto());

        final UserGroupDto update = new UserGroupDto();
        update.name = "Updated Group Name";

        final UserGroupViewDto updated = this.userGroupService.updateGroup(created.publicId, update);

        assertEquals("Updated Group Name", updated.name);
    }

    @Test
    @DisplayName("updateGroup refuses an unknown group publicId")
    @TestTransaction
    void testUpdateGroup_unknownGroup_refused() {
        final UserGroupDto update = new UserGroupDto();
        update.name = "Updated Group Name";

        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.updateGroup("00000000000000000000nonexistent", update));
        assertEquals("Group not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("patchGroup updates only provided fields")
    @TestTransaction
    void testPatchGroup_updatesName() {
        final UserGroupViewDto created = this.userGroupService.createGroup(this.buildDto());
        final var entity = this.userGroupRepository.findByPublicId(created.publicId).orElseThrow();

        final UserGroupDto patch = new UserGroupDto();
        patch.name = "Patched Group Name";

        final UserGroupViewDto patched = this.userGroupService.patchGroup(entity.id, patch);

        assertEquals("Patched Group Name", patched.name);
    }

    @Test
    @DisplayName("searchGroups with blank query returns all groups")
    @TestTransaction
    void testSearchGroups_blank() {
        this.userGroupService.createGroup(this.buildDto());
        final var results = this.userGroupService.searchGroups(CREDENTIALS, "");
        assertNotNull(results);
        assertFalse(results.isEmpty(), "Blank query should return all groups");
    }

    @Test
    @DisplayName("searchGroups with non-matching term returns empty list")
    @TestTransaction
    void testSearchGroups_noMatch() {
        final var results = this.userGroupService.searchGroups(CREDENTIALS, "zzz_nonexistent_group_xyz");
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getAllGroups returns non-null list that includes a newly created group")
    @TestTransaction
    void testGetAllGroups() {
        final UserGroupViewDto created = this.userGroupService.createGroup(this.buildDto());

        final var all = this.userGroupService.getAllGroups(CREDENTIALS);
        assertNotNull(all);
        assertTrue(all.stream().anyMatch(g -> g.publicId.equals(created.publicId)),
                "Newly created group should appear in getAllGroups");
    }

    @Test
    @DisplayName("patchGroup throws NOT_FOUND for unknown group id")
    @TestTransaction
    void patchGroup_notFound_throwsNotFound() {
        final UserGroupDto patch = new UserGroupDto();
        patch.name = "Irrelevant";
        final var thrown =
                assertThrows(WebApplicationException.class, () -> this.userGroupService.patchGroup(-999L, patch));
        assertEquals(Response.Status.NOT_FOUND.getStatusCode(), thrown.getResponse().getStatus());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses an unknown userPublicId")
    @TestTransaction
    void addUserToGroup_userNotFound_refused() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup("00000000000000000000nonexistent", group.publicId));
        assertEquals("User not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses an unknown groupPublicId")
    @TestTransaction
    void addUserToGroup_groupNotFound_refused() {
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, "00000000000000000000nonexistent"));
        assertEquals("Group not found", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses a user who is already a member")
    @TestTransaction
    void addUserToGroup_alreadyMember_refused() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");
        this.userGroupService.addUserToGroup(student.publicId, group.publicId);
        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, group.publicId));
        assertEquals("User is already in this group", thrown.getMessage());
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("addUserToGroup refuses an add that gets past the membership check and fails the unique constraint")
    @TestTransaction
    void addUserToGroup_uniqueViolation_refused() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        this.userGroupService.addUserToGroup(student.publicId, group.publicId);
        final var groupEntity = this.userGroupRepository.findByPublicId(group.publicId).orElseThrow();
        // As when another administrator adds the same user between the check and the insert
        Mockito.doReturn(false).when(this.userGroupMetaRepository).isUserInGroup(student.id, groupEntity.id);

        final var thrown = assertThrows(ValidationException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, group.publicId));

        assertEquals("User is already in this group", thrown.getMessage());
        assertEquals(ConstraintKind.UNIQUE,
                assertInstanceOf(ConstraintViolationException.class, thrown.getCause()).getKind());
    }

    @SuppressWarnings("NullAway")
    @ParameterizedTest(name = "{0}")
    @MethodSource("failuresOtherThanUnique")
    @DisplayName("addUserToGroup lets a persistence failure other than a unique violation through unchanged")
    @TestTransaction
    void addUserToGroup_otherPersistenceFailure(final PersistenceException failure) {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        // Stubbing the flush also pins that it runs inside the try; a real failure of this insert arises at persist
        Mockito.doThrow(failure).when(this.userGroupMetaRepository).flush();

        assertSame(failure, assertThrows(PersistenceException.class,
                () -> this.userGroupService.addUserToGroup(student.publicId, group.publicId)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("removeUserFromGroup returns false when user is not a member")
    @TestTransaction
    void removeUserFromGroup_notMember_returnsFalse() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student, "Seeded student1 should exist");
        final boolean removed = this.userGroupService.removeUserFromGroup(student.publicId, group.publicId);
        assertFalse(removed);
    }

    @Test
    @DisplayName("searchGroups with matching query returns results")
    @TestTransaction
    void testSearchGroups_match() {
        final UserGroupDto dto = this.buildDto();
        final String uniqueName = "AlgebraSearchGroup_" + UUID.randomUUID().toString().substring(0, 8);
        dto.name = uniqueName;
        this.userGroupService.createGroup(dto);

        final var results = this.userGroupService.searchGroups(CREDENTIALS, uniqueName);
        assertNotNull(results);
        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(g -> uniqueName.equals(g.name)));
    }

    @SuppressWarnings("NullAway")
    @Test
    @DisplayName("getGroupsForUser returns groups after adding user")
    @TestTransaction
    void testGetGroupsForUser_returnsMembership() {
        final UserGroupViewDto group = this.userGroupService.createGroup(this.buildDto());
        final var student = this.userRepository.findByUsername("student1");
        assertNotNull(student);
        this.userGroupService.addUserToGroup(student.publicId, group.publicId);

        final var groups = this.userGroupService.getGroupsForUser(CREDENTIALS, student.publicId);
        assertNotNull(groups);
        assertTrue(groups.stream().anyMatch(g -> g.publicId.equals(group.publicId)),
                "student1 should be in the newly created group");
    }

    @Test
    @DisplayName("Group reads require the administration view once per call, also when they delegate")
    @TestTransaction
    void shouldRequireAdminViewForGroupReads() {
        this.userGroupService.getAllGroups(CREDENTIALS);
        this.userGroupService.searchGroups(CREDENTIALS, "");
        this.userGroupService.getGroupsForUser(CREDENTIALS, "00000000000000000000000000");

        verify(this.permissionService, Mockito.times(3)).requireAdminView(CREDENTIALS);
    }

    @Test
    @DisplayName("Group reads propagate the refusal and return no data")
    @TestTransaction
    void shouldRefuseGroupReadsWithoutAdminView() {
        Mockito.doThrow(new PermissionDeniedException("view the administration")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(PermissionDeniedException.class, () -> this.userGroupService.getAllGroups(CREDENTIALS));
        assertThrows(PermissionDeniedException.class, () -> this.userGroupService.searchGroups(CREDENTIALS, ""));
        assertThrows(PermissionDeniedException.class,
                () -> this.userGroupService.getGroupsForUser(CREDENTIALS, "00000000000000000000000000"));
    }

    @Test
    @DisplayName("A session that ended refuses the group read")
    @TestTransaction
    void shouldRefuseGroupReadOfEndedSession() {
        Mockito.doThrow(new ValidationException("session ended")).when(this.permissionService)
                .requireAdminView(CREDENTIALS);

        assertThrows(ValidationException.class, () -> this.userGroupService.getAllGroups(CREDENTIALS));
    }

    /** Persistence failures of a membership insert that are not a unique violation. */
    static Stream<Arguments> failuresOtherThanUnique() {
        return Stream.of(Arguments.of(Named.of("plain", new PersistenceException("Connection lost"))),
                Arguments.of(Named.of("foreign key",
                        new ConstraintViolationException("Foreign key failed",
                                new SQLException("Foreign key failed", "23503"), ConstraintKind.FOREIGN_KEY,
                                "user_groups_meta_user_id_fkey"))));
    }
}
