-- V3: no query filters comments by session_id any more, so the index V2 created for that
-- only adds a write to every comment insert. The session_id column itself stays. V3 also
-- makes the comments trigger stamp last_edit only when the text changes (second section), and
-- moves each reply stored below another reply up to the top-level comment of its thread (last
-- section but one), since threads are one level deep and deeper replies were never shown. The
-- last section decodes the HTML encoding in stored lesson names, exercise content and comment
-- content, leaving their last_edit alone.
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

-- Stored text: decode the HTML encoding the lesson, exercise and comment services stored it in.
-- 4.0.x, and 5.0.0 before this change, passed lessons.name, exercises.content and comments.content
-- through the HTML sanitizer, which encoded & < > " ' + = @ and the backtick, every supplementary
-- and many BMP code points as &#x...; entities, and a { at the end or before another { as
-- {<!-- -->; it is no longer applied.
-- The decode is one pass, so a text typed as "&lt;" (stored &amp;lt;) comes back as "&lt;".
-- It must never be run twice by hand: a second pass would decode that "&lt;" again.
-- What the sanitizer removed (tags, controls, CR) cannot be restored. Rows without an entity are
-- not touched.
-- The decode is not an edit, so the last_edit triggers of the three tables are held off while it
-- runs: otherwise every decoded comment would show "(edited)" and the exercise list would show a
-- new last_edit. (V3 already replaces comments_set_last_edit, so it already needs the table
-- owner's rights, which ALTER TABLE needs too.) The decode logic is a function that exists only
-- for this section.
CREATE FUNCTION decode_sanitized_html(encoded text) RETURNS text
    LANGUAGE sql IMMUTABLE
AS $decode$
    SELECT string_agg(CASE
                          WHEN t.m[1] IS NOT NULL THEN chr(('x' || lpad(t.m[1], 8, '0'))::bit(32)::int)
                          WHEN t.m[2] = '&amp;' THEN '&'
                          WHEN t.m[2] = '&lt;' THEN '<'
                          WHEN t.m[2] = '&gt;' THEN '>'
                          WHEN t.m[2] = '&#34;' THEN '"'
                          WHEN t.m[2] = '&#39;' THEN ''''
                          WHEN t.m[2] = '&#43;' THEN '+'
                          WHEN t.m[2] = '&#61;' THEN '='
                          WHEN t.m[2] = '&#64;' THEN '@'
                          WHEN t.m[2] = '&#96;' THEN '`'
                          WHEN t.m[2] = '{<!-- -->' THEN '{'
                          ELSE t.m[3]
                      END, '' ORDER BY t.ord)
    FROM regexp_matches(encoded,
        '&#x([0-9a-f]{1,6});|(&amp;|&lt;|&gt;|&#34;|&#39;|&#43;|&#61;|&#64;|&#96;|\{<!-- -->)|([^&{]+|[&{])',
        'g') WITH ORDINALITY AS t(m, ord)
$decode$;

ALTER TABLE lessons DISABLE TRIGGER lessons_set_last_edit;
UPDATE lessons
SET name = decode_sanitized_html(name)
WHERE (name LIKE '%&%' OR name LIKE '%{<!-- -->%')
  AND decode_sanitized_html(name) <> name;
ALTER TABLE lessons ENABLE TRIGGER lessons_set_last_edit;

ALTER TABLE exercises DISABLE TRIGGER exercises_set_last_edit;
UPDATE exercises
SET content = decode_sanitized_html(content)
WHERE (content LIKE '%&%' OR content LIKE '%{<!-- -->%')
  AND decode_sanitized_html(content) <> content;
ALTER TABLE exercises ENABLE TRIGGER exercises_set_last_edit;

ALTER TABLE comments DISABLE TRIGGER comments_set_last_edit;
UPDATE comments
SET content = decode_sanitized_html(content)
WHERE (content LIKE '%&%' OR content LIKE '%{<!-- -->%')
  AND decode_sanitized_html(content) <> content;
ALTER TABLE comments ENABLE TRIGGER comments_set_last_edit;

DROP FUNCTION decode_sanitized_html(text);
