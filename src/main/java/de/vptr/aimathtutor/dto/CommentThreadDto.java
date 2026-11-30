package de.vptr.aimathtutor.dto;

import java.util.List;

/**
 * One top-level comment and its newest visible replies.
 *
 * @param comment
 *            the top-level comment; a deleted one (status {@code DELETED}), kept for its visible replies, is a
 *            placeholder without content, last edit or author name
 * @param replies
 *            its newest visible replies, oldest first, copied on construction; empty when it has none
 * @param hasEarlierReplies
 *            whether it has older visible replies than {@code replies}
 */
public record CommentThreadDto(CommentViewDto comment, List<CommentViewDto> replies, boolean hasEarlierReplies) {

    public CommentThreadDto {
        replies = List.copyOf(replies);
    }
}
