-- V3: no query filters comments by session_id any more, so the index V2 created for that
-- only adds a write to every comment insert. The session_id column itself stays. V3 also
-- makes the comments trigger stamp last_edit only when the text changes (second section),
-- moves each reply stored below another reply up to the top-level comment of its thread (third
-- section), since threads are one level deep and deeper replies were never shown, and removes
-- the request for suggested next steps from the seeded math-tutoring prompt (fourth section).
-- It also moves the seeded OpenAI model from gpt-5-nano, which OpenAI shuts down on
-- 2026-12-11, to gpt-6-luna, raises the seeded OpenAI token limit to 8192 because a reasoning
-- model's reasoning counts against it, and deletes the OpenAI temperature setting, which
-- requests no longer send (last section).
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

-- Nothing reads suggested next steps, so the default math-tutoring prompt no longer asks for
-- them: the suggestedNextSteps key and its guideline line go. Only the unedited seed (V1's text,
-- identical to every 4.0.x release's) matches; a prompt an operator edited keeps its text. Once
-- rewritten the row no longer matches, so running this again changes nothing. The
-- ai_config_set_last_edit trigger stamps last_edit.
UPDATE ai_config
SET config_value = 'Provide feedback in the following JSON format:
{
  "type": "POSITIVE" or "CORRECTIVE" or "HINT" or "SUGGESTION",
  "message": "Your brief, encouraging feedback (ONE sentence only)",
  "hints": [],
  "confidence": 0.0 to 1.0
}

IMPORTANT Guidelines:
- Keep message to ONE SHORT sentence (max 15 words)
- Be encouraging but not overly enthusiastic
- If the action is correct, give brief praise
- If incorrect, point out the error gently
- Only provide hints array if student made a mistake (max 1-2 hints)
- Do NOT provide hints for correct actions
- Be specific about what they did, not generic
- In the "message" field, write mathematical expressions in LaTeX: wrap inline math in single $...$ and display math in $$...$$', version = version + 1
WHERE config_key = 'ai.prompt.math.tutoring.postfix'
  AND config_value = 'Provide feedback in the following JSON format:
{
  "type": "POSITIVE" or "CORRECTIVE" or "HINT" or "SUGGESTION",
  "message": "Your brief, encouraging feedback (ONE sentence only)",
  "hints": [],
  "suggestedNextSteps": [],
  "confidence": 0.0 to 1.0
}

IMPORTANT Guidelines:
- Keep message to ONE SHORT sentence (max 15 words)
- Be encouraging but not overly enthusiastic
- If the action is correct, give brief praise
- If incorrect, point out the error gently
- Only provide hints array if student made a mistake (max 1-2 hints)
- Do NOT provide hints for correct actions
- Leave suggestedNextSteps empty unless specifically needed
- Be specific about what they did, not generic
- In the "message" field, write mathematical expressions in LaTeX: wrap inline math in single $...$ and display math in $$...$$';

-- OpenAI shuts down gpt-5-nano on 2026-12-11; gpt-6-luna is its named replacement. Only rows
-- still holding V1's seed value change, so a second run changes nothing and another model is
-- kept; a limit an operator set to 2000 is raised too, since nothing tells it from the seed.
UPDATE ai_config SET config_value = 'gpt-6-luna', version = version + 1
WHERE config_key = 'openai.model' AND config_value = 'gpt-5-nano';
UPDATE ai_config SET config_value = '8192', version = version + 1
WHERE config_key = 'openai.max-tokens' AND config_value = '2000';
-- OpenAI requests no longer send a temperature, and nothing reads this key.
DELETE FROM ai_config WHERE config_key = 'openai.temperature';
