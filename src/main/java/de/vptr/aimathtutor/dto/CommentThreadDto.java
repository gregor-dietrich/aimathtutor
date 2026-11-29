package de.vptr.aimathtutor.dto;

import java.util.List;

/**
 * One top-level comment and its visible replies.
 *
 * @param comment
 *            the top-level comment
 * @param replies
 *            its visible replies, oldest first, copied on construction; empty when it has none
 */
public record CommentThreadDto(CommentViewDto comment, List<CommentViewDto> replies) {

    public CommentThreadDto {
        replies = List.copyOf(replies);
    }
}
