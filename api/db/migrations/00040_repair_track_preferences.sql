-- +goose Up
-- A patch with a single category used to append a JSON null to the other one, turning its rules into an array of
-- successive patches. Their objects are merged back in order, the latest rule winning.
UPDATE users
SET track_preferences = (
    SELECT jsonb_object_agg(category.key, CASE jsonb_typeof(category.value)
        WHEN 'array' THEN (
            SELECT coalesce(jsonb_object_agg(rule.key, rule.value ORDER BY patch.position), '{}')
            FROM jsonb_array_elements(category.value) WITH ORDINALITY AS patch(rules, position),
                 jsonb_each(CASE jsonb_typeof(patch.rules) WHEN 'object' THEN patch.rules ELSE '{}' END) AS rule
        )
        ELSE category.value
    END)
    FROM jsonb_each(track_preferences) AS category
)
WHERE jsonb_typeof(track_preferences->'audio') = 'array'
   OR jsonb_typeof(track_preferences->'subtitles') = 'array';

-- +goose Down
SELECT 1;
