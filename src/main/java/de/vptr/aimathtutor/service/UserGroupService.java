package de.vptr.aimathtutor.service;

import java.util.List;
import java.util.Objects;

import jakarta.annotation.Nullable;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.ValidationException;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;

import de.vptr.aimathtutor.dto.SessionCredentials;
import de.vptr.aimathtutor.dto.UserGroupDto;
import de.vptr.aimathtutor.dto.UserGroupFilter;
import de.vptr.aimathtutor.dto.UserGroupViewDto;
import de.vptr.aimathtutor.dto.UserViewDto;
import de.vptr.aimathtutor.entity.UserEntity;
import de.vptr.aimathtutor.entity.UserGroupEntity;
import de.vptr.aimathtutor.entity.UserGroupMetaEntity;
import de.vptr.aimathtutor.exception.PermissionDeniedException;
import de.vptr.aimathtutor.repository.UserGroupMetaRepository;
import de.vptr.aimathtutor.repository.UserGroupRepository;
import de.vptr.aimathtutor.repository.UserRepository;
import de.vptr.aimathtutor.service.security.PermissionService;
import de.vptr.aimathtutor.util.AppConstants;
import de.vptr.aimathtutor.util.SearchPatternUtil;
import de.vptr.aimathtutor.util.StoredTextUtil;

/**
 * Service for managing user groups and group membership. Provides group CRUD operations and user membership management
 * via {@link UserGroupMetaEntity}. Maintains many-to-many relationships between users and groups.
 */
@ApplicationScoped
public class UserGroupService {

    private static final String ALREADY_MEMBER_MESSAGE = "User is already in this group";

    @Inject
    UserGroupRepository userGroupRepository;

    @Inject
    UserRepository userRepository;

    @Inject
    UserGroupMetaRepository userGroupMetaRepository;

    @Inject
    PermissionService permissionService;

    /**
     * Retrieves all user groups.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @return a list of all {@link UserGroupViewDto}s
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserGroupViewDto> getAllGroups(@Nullable final SessionCredentials credentials) {
        this.permissionService.requireAdminView(credentials);
        return this.findAllGroups();
    }

    private List<UserGroupViewDto> findAllGroups() {
        return this.userGroupRepository.findAll().stream().map(UserGroupViewDto::new).toList();
    }

    /**
     * Retrieves the groups that meet all conditions of the filter.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param filter
     *            the conditions; see {@link UserGroupFilter}
     * @return the matching {@link UserGroupViewDto}s, newest first
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserGroupViewDto> findGroups(@Nullable final SessionCredentials credentials,
            final UserGroupFilter filter) {
        this.permissionService.requireAdminView(credentials);
        return this.userGroupRepository.findFiltered(filter).stream().map(UserGroupViewDto::new).toList();
    }

    /**
     * Retrieves all users in a specific group.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param groupPublicId
     *            the group public ID
     * @return a list of {@link UserViewDto}s in the group
     * @throws ValidationException
     *             if the session has ended or the group is not found
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserViewDto> getUsersInGroup(@Nullable final SessionCredentials credentials,
            final String groupPublicId) {
        this.permissionService.requireAdminView(credentials);
        final UserGroupEntity group = this.userGroupRepository.findByPublicId(groupPublicId).orElse(null);
        if (group == null) {
            throw new ValidationException("Group not found");
        }
        final var metas = this.userGroupMetaRepository.findByGroupPublicIdWithUsers(groupPublicId);
        return metas.stream().map(meta -> new UserViewDto(Objects.requireNonNull(meta.user))).toList();
    }

    /**
     * Retrieves all groups that a specific user belongs to.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param userPublicId
     *            the user public ID
     * @return a list of {@link UserGroupViewDto}s the user is in
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserGroupViewDto> getGroupsForUser(@Nullable final SessionCredentials credentials,
            final String userPublicId) {
        this.permissionService.requireAdminView(credentials);
        final var metas = this.userGroupMetaRepository.findByUserPublicId(userPublicId);
        return metas.stream().map(meta -> new UserGroupViewDto(Objects.requireNonNull(meta.group))).toList();
    }

    /**
     * Creates a new user group.
     *
     * @param groupDto
     *            the group data transfer object with name
     * @return the created {@link UserGroupViewDto}
     * @throws ValidationException
     *             if name is missing, displays as blank, holds U+0000 or is longer than
     *             {@value AppConstants#USER_GROUP_NAME_MAX_LENGTH} characters, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not add groups
     */
    @Transactional
    public UserGroupViewDto createGroup(final @Valid UserGroupDto groupDto) {
        this.permissionService.requireUserGroupAdd();

        StoredTextUtil.requireStorableName(groupDto.name, "Name is required", AppConstants.USER_GROUP_NAME_MAX_LENGTH);

        final UserGroupEntity group = new UserGroupEntity();
        // Stored without HTML encoding: every view escapes it where it shows it
        group.name = groupDto.name;
        this.userGroupRepository.persist(group);

        return new UserGroupViewDto(group);
    }

    /**
     * Completely replaces a user group (PUT semantics).
     *
     * @param publicId
     *            the group public ID to update
     * @param groupDto
     *            the new group data with name
     * @return the updated {@link UserGroupViewDto}
     * @throws ValidationException
     *             if the group is not found, name is missing, displays as blank, holds U+0000 or is longer than
     *             {@value AppConstants#USER_GROUP_NAME_MAX_LENGTH} characters, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit groups
     */
    @Transactional
    public UserGroupViewDto updateGroup(final String publicId, final @Valid UserGroupDto groupDto) {
        this.permissionService.requireUserGroupEdit();

        StoredTextUtil.requireStorableName(groupDto.name, "Name is required", AppConstants.USER_GROUP_NAME_MAX_LENGTH);

        final UserGroupEntity existingGroup = this.userGroupRepository.findByPublicId(publicId).orElse(null);
        if (existingGroup == null) {
            throw new ValidationException("Group not found");
        }

        // Complete replacement (PUT semantics)
        existingGroup.name = groupDto.name;
        this.userGroupRepository.persist(existingGroup);

        return new UserGroupViewDto(existingGroup);
    }

    /**
     * Deletes a user group by public ID.
     *
     * @param publicId
     *            the group public ID to delete
     * @return {@code true} if deletion succeeded, {@code false} if group not found
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not delete groups
     */
    @Transactional
    public boolean deleteGroup(final String publicId) {
        this.permissionService.requireUserGroupDelete();
        return this.userGroupRepository.deleteByPublicId(publicId);
    }

    /**
     * Adds a user to a group membership. Creates a {@link UserGroupMetaEntity} association between user and group.
     *
     * @param userPublicId
     *            the user public ID to add
     * @param groupPublicId
     *            the group public ID to add user to
     * @return the created {@link UserGroupMetaEntity} membership record
     * @throws ValidationException
     *             if the user or group is not found, the user is already in the group, or the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit groups
     */
    @Transactional
    public UserGroupMetaEntity addUserToGroup(final String userPublicId, final String groupPublicId) {
        this.permissionService.requireUserGroupEdit();

        final UserEntity user = this.userRepository.findByPublicId(userPublicId).orElse(null);
        final UserGroupEntity group = this.userGroupRepository.findByPublicId(groupPublicId).orElse(null);

        if (user == null) {
            throw new ValidationException("User not found");
        }
        if (group == null) {
            throw new ValidationException("Group not found");
        }
        if (this.userGroupMetaRepository.isUserInGroup(Objects.requireNonNull(user.id),
                Objects.requireNonNull(group.id))) {
            throw new ValidationException(ALREADY_MEMBER_MESSAGE);
        }

        final var meta = new UserGroupMetaEntity();
        meta.user = user;
        meta.group = group;
        this.persistMembership(meta);
        return meta;
    }

    private void persistMembership(final UserGroupMetaEntity meta) {
        try {
            this.userGroupMetaRepository.persist(meta);
            this.userGroupMetaRepository.flush();
        } catch (final ConstraintViolationException e) {
            // UNIQUE is (user_id, group_id), as id and public_id are generated: an add that got past isUserInGroup
            throw e.getKind() == ConstraintKind.UNIQUE ? new ValidationException(ALREADY_MEMBER_MESSAGE, e) : e;
        }
    }

    /**
     * Removes a user from a group membership.
     *
     * @param userPublicId
     *            the user public ID to remove
     * @param groupPublicId
     *            the group public ID to remove user from
     * @return {@code true} if removal succeeded, {@code false} if membership not found
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not edit groups
     */
    @Transactional
    public boolean removeUserFromGroup(final String userPublicId, final String groupPublicId) {
        this.permissionService.requireUserGroupEdit();

        final var meta = this.userGroupMetaRepository.findByUserPublicIdAndGroupPublicId(userPublicId, groupPublicId);
        if (meta == null) {
            return false;
        }
        this.userGroupMetaRepository.delete(meta);
        return true;
    }

    /**
     * Searches groups by name using the provided query string (case-insensitive). Returns all groups if query is null
     * or blank.
     *
     * @param credentials
     *            the credentials of the calling session, captured on the UI thread
     * @param query
     *            the search query string (group name match)
     * @return a list of matching {@link UserGroupViewDto}s
     * @throws ValidationException
     *             if the session has ended
     * @throws PermissionDeniedException
     *             if the caller may not view the administration
     */
    @Transactional
    public List<UserGroupViewDto> searchGroups(@Nullable final SessionCredentials credentials, final String query) {
        this.permissionService.requireAdminView(credentials);
        if (query == null || query.isBlank()) {
            return this.findAllGroups();
        }
        final var pattern = SearchPatternUtil.containsPattern(query.trim());
        return this.userGroupRepository.search(pattern).stream().map(UserGroupViewDto::new).toList();
    }
}
