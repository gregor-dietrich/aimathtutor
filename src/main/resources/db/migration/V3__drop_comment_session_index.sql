-- V3: no query filters comments by session_id any more, so the index V2 created for that
-- only adds a write to every comment insert. The session_id column itself stays. V3 also
-- moves each reply stored below another reply up to the top-level comment of its thread
-- (last section), since threads are one level deep and deeper replies were never shown.
--
-- IF EXISTS: indexes on adopted databases may have been managed by hand (see V2), so it
-- may already be gone.

DROP INDEX IF EXISTS idx_comment_session_created;

-- Threads are one level deep: a reply to a reply is now stored under the top-level comment of
-- its thread, because only the replies of top-level comments are displayed. Re-parent the rows
-- stored deeper before that. The recursive CTE walks down from every top-level comment
-- (parent_comment_id IS NULL), so a row on a cycle, which has no root, is left alone, and only
-- rows whose parent is not already their root are updated.
--
-- comments_set_last_edit stamps last_edit on every UPDATE, and the UI shows "(edited)" whenever
-- last_edit is set, so it is disabled around the re-parenting: moving a comment is not an edit.
-- (The migration runs in one transaction, which holds the table lock until it commits.)
ALTER TABLE comments DISABLE TRIGGER comments_set_last_edit;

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

ALTER TABLE comments ENABLE TRIGGER comments_set_last_edit;
