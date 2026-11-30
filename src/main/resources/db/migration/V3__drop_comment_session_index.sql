-- V3: no query filters comments by session_id any more, so the index V2 created for that
-- only adds a write to every comment insert. The session_id column itself stays. V3 also
-- makes the comments trigger stamp last_edit only when the text changes (second section), and
-- moves each reply stored below another reply up to the top-level comment of its thread (last
-- section), since threads are one level deep and deeper replies were never shown.
--
-- IF EXISTS: indexes on adopted databases may have been managed by hand (see V2), so it
-- may already be gone.

DROP INDEX IF EXISTS idx_comment_session_created;

-- The UI shows "(edited)" whenever last_edit is set, and V1's trigger stamps it on every UPDATE,
-- so any UPDATE that leaves the text alone reads as an edit: a report (flags_count), a moderation
-- or soft delete (status), the deletion of an account the comment references (ON DELETE SET
-- NULL), and the re-parenting below. Stamp it only when the text changes. V1 is not run on a
-- database adopted from 4.0.x, which already has the unconditional trigger, so the trigger is
-- replaced here rather than in V1. Rows stamped before this migration keep their value: nothing
-- reliably tells such a stamp from an edit's.
CREATE OR REPLACE TRIGGER comments_set_last_edit
    BEFORE UPDATE ON comments
    FOR EACH ROW
    WHEN (OLD.content IS DISTINCT FROM NEW.content)
    EXECUTE FUNCTION update_last_edit();

-- Threads are one level deep: a reply to a reply is now stored under the top-level comment of
-- its thread, because only the replies of top-level comments are displayed. Re-parent the rows
-- stored deeper before that. The recursive CTE walks down from every top-level comment
-- (parent_comment_id IS NULL), so a row on a cycle, which has no root, is left alone, and only
-- rows whose parent is not already their root are updated. Moving a comment leaves its text
-- alone, so the trigger above does not stamp it.

WITH RECURSIVE chain (id, root_id) AS (
    SELECT id, id FROM comments WHERE parent_comment_id IS NULL
    UNION ALL
    SELECT c.id, chain.root_id FROM comments c JOIN chain ON c.parent_comment_id = chain.id
)
UPDATE comments c
SET parent_comment_id = chain.root_id
FROM chain
WHERE c.id = chain.id
  AND c.parent_comment_id IS NOT NULL
  AND c.parent_comment_id <> chain.root_id;
