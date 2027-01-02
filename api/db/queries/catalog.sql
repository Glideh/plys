-- name: CanAccessLibrary :one
SELECT EXISTS (
    SELECT 1 FROM libraries l
    WHERE l.id = @library_id
      AND (@is_admin::bool OR NOT l.restricted
           OR EXISTS (SELECT 1 FROM library_access a WHERE a.library_id = l.id AND a.user_id = @user_id))
);

-- name: ListKindLibraries :many
-- Libraries of one kind readable by the caller.
SELECT l.id, l.name FROM libraries l
WHERE l.kind = @kind
  AND (@is_admin::bool OR NOT l.restricted
       OR EXISTS (SELECT 1 FROM library_access a WHERE a.library_id = l.id AND a.user_id = @user_id))
ORDER BY lower(l.name), l.id;

-- name: ListLibraryAccess :many
SELECT library_id, user_id FROM library_access;

-- name: ListCatalogFilterOptions :many
WITH libs AS (
  SELECT l.id FROM libraries l
  WHERE l.kind = @kind
    AND (sqlc.narg('library_id')::uuid IS NULL OR l.id = sqlc.narg('library_id')::uuid)
    AND (@is_admin::bool OR NOT l.restricted OR EXISTS (
      SELECT 1 FROM library_access a WHERE a.library_id = l.id AND a.user_id = @user_id))
), visible AS (
  SELECT DISTINCT coalesce(p.parent_id, x.parent_id, x.id) AS root_id
  FROM media_files f JOIN items x ON x.id = f.item_id
  JOIN libs ON libs.id = x.library_id
  LEFT JOIN items p ON p.id = x.parent_id
  WHERE f.missing_since IS NULL
), entries AS (
  SELECT
    facet.key::text AS category, coalesce(entry->>'id', '')::text AS id,
    coalesce(entry->>'label', '')::text AS label
  FROM items i JOIN visible ON visible.root_id = i.id
  CROSS JOIN LATERAL jsonb_each(i.filter_labels) AS facet
  CROSS JOIN LATERAL jsonb_array_elements(facet.value) AS entry
  WHERE (@category::text = '' OR facet.key = @category)
    AND (@query::text = '' OR facet.key IN ('languages', 'countries') OR search_fold(entry->>'label') ILIKE search_fold(@query) OR entry->>'id' = ANY(@selected::text[]))
), options AS (
  SELECT DISTINCT ON (category, id) category, id, label FROM entries ORDER BY category, id, label
), ranked AS (
  SELECT category, id, label, row_number() OVER (PARTITION BY category ORDER BY (id = ANY(@selected::text[])) DESC, label, id) AS position
  FROM options
)
SELECT category, id, label FROM ranked
WHERE position <= CASE WHEN category IN ('languages', 'countries') THEN 250 ELSE 50 END
ORDER BY category, label, id;

-- name: SetLibraryRestricted :exec
UPDATE libraries SET restricted = $2, updated_at = now() WHERE id = $1;

-- name: ClearLibraryAccess :exec
DELETE FROM library_access WHERE library_id = $1;

-- name: AddLibraryAccess :exec
INSERT INTO library_access (library_id, user_id) VALUES ($1, $2) ON CONFLICT DO NOTHING;

-- name: ListLibraryItems :many
-- Top-level entries of a library; entries whose files are all missing are hidden.
-- Each file is mapped once to its top-level ancestor: a per-entry subquery over all files was quadratic.
-- Technical filters (resolution, audio) narrow the files: an entry matches when one of its files does.
WITH visible AS (
    SELECT DISTINCT COALESCE(p.parent_id, x.parent_id, x.id) AS root_id
    FROM media_files f
    JOIN items x ON x.id = f.item_id
    LEFT JOIN items p ON p.id = x.parent_id
    WHERE f.missing_since IS NULL AND x.library_id = @library_id
      AND ((@filters::jsonb->>'resolution') IS NULL OR media_resolution(f.streams) = @filters::jsonb->>'resolution')
      AND ((@filters::jsonb->>'audio') IS NULL OR (@filters::jsonb->>'audio') = ANY(media_audio_formats(f.streams)))
),
-- Episodes still to watch per series, for the badge of the grid.
unwatched AS (
    SELECT sn.parent_id AS series_id, count(DISTINCT x.id)::int AS n
    FROM media_files f
    JOIN items x ON x.id = f.item_id AND x.kind = 'episode'
    JOIN items sn ON sn.id = x.parent_id
    LEFT JOIN playback_progress pr ON pr.item_id = x.id AND pr.user_id = @user_id
    WHERE f.missing_since IS NULL AND x.library_id = @library_id AND pr.watched IS NOT TRUE
    GROUP BY sn.parent_id
),
-- Last time the user played anything of an entry (itself or an episode), for the "watched" sort.
last_seen AS (
    SELECT COALESCE(p.parent_id, x.parent_id, x.id) AS root_id, max(pr.updated_at)::timestamptz AS at
    FROM playback_progress pr
    JOIN items x ON x.id = pr.item_id
    LEFT JOIN items p ON p.id = x.parent_id
    WHERE pr.user_id = @user_id AND x.library_id = @library_id
    GROUP BY 1
),
-- Playing time of an entry, for the "duration" sort: its longest version, added up over the episodes of a series.
durations AS (
    SELECT root_id, sum(seconds)::double precision AS seconds FROM (
        SELECT COALESCE(p.parent_id, x.parent_id, x.id) AS root_id, max(f.duration_seconds) AS seconds
        FROM media_files f
        JOIN items x ON x.id = f.item_id
        LEFT JOIN items p ON p.id = x.parent_id
        WHERE @sort::text = 'duration' AND f.missing_since IS NULL AND x.library_id = @library_id
        GROUP BY 1, x.id
    ) per_item
    GROUP BY root_id
)
SELECT i.id, i.kind, i.title, i.year, i.poster_path, i.thumb_path, i.rating, i.match_status,
       (SELECT count(*) FROM items e JOIN items s ON e.parent_id = s.id WHERE s.parent_id = i.id)::int AS episode_count,
       COALESCE(u.n, 0)::int AS unwatched_count,
       COALESCE(pw.watched, false) AS watched,
       count(*) OVER ()::int AS total
FROM items i
LEFT JOIN unwatched u ON u.series_id = i.id
LEFT JOIN playback_progress pw ON pw.item_id = i.id AND pw.user_id = @user_id
LEFT JOIN last_seen ls ON ls.root_id = i.id
LEFT JOIN durations d ON d.root_id = i.id
WHERE i.library_id = @library_id AND i.parent_id IS NULL
  AND (@query::text = '' OR search_fold(i.title) ILIKE search_fold(@query) OR search_fold(i.original_title) ILIKE search_fold(@query))
  AND ((@filters::jsonb->>'unidentified') IS NULL OR i.match_status = 'unmatched')
  AND ((@filters::jsonb->>'yearMin') IS NULL OR i.year >= (@filters::jsonb->>'yearMin')::integer)
  AND ((@filters::jsonb->>'yearMax') IS NULL OR i.year <= (@filters::jsonb->>'yearMax')::integer)
  AND ((@filters::jsonb->>'ratingMin') IS NULL OR i.rating >= (@filters::jsonb->>'ratingMin')::real)
  AND ((@filters::jsonb->>'votesMin') IS NULL OR i.vote_count >= (@filters::jsonb->>'votesMin')::integer)
  AND ((@filters::jsonb->>'runtimeMin') IS NULL OR (i.kind = 'movie' AND i.runtime_minutes >= (@filters::jsonb->>'runtimeMin')::integer))
  AND ((@filters::jsonb->>'runtimeMax') IS NULL OR (i.kind = 'movie' AND i.runtime_minutes <= (@filters::jsonb->>'runtimeMax')::integer))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'genres'), 0) = 0 OR i.genre_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'genres')))
  AND NOT (i.genre_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'excludeGenres')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'actors'), 0) = 0 OR i.actor_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'actors')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'creators'), 0) = 0 OR i.creator_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'creators')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'keywords'), 0) = 0 OR i.keyword_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'keywords')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'languages'), 0) = 0 OR i.original_language = ANY(ARRAY(SELECT value FROM jsonb_array_elements_text(@filters::jsonb->'languages'))))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'countries'), 0) = 0 OR i.countries && ARRAY(SELECT value FROM jsonb_array_elements_text(@filters::jsonb->'countries')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'tmdbCollections'), 0) = 0 OR i.tmdb_collection_id = ANY(ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'tmdbCollections'))))
  AND i.id IN (SELECT root_id FROM visible)
-- reverse flips the order of the sort key only: unknown values stay last and ties stay in title order.
ORDER BY
    CASE WHEN @sort::text = 'title' AND @reverse::bool THEN i.sort_title END DESC,
    CASE WHEN @sort::text = 'year' AND NOT @reverse::bool THEN i.year END DESC NULLS LAST,
    CASE WHEN @sort::text = 'year' AND @reverse::bool THEN i.year END ASC NULLS LAST,
    CASE WHEN @sort::text = 'added' AND NOT @reverse::bool THEN i.created_at END DESC,
    CASE WHEN @sort::text = 'added' AND @reverse::bool THEN i.created_at END ASC,
    CASE WHEN @sort::text = 'rating' AND NOT @reverse::bool THEN i.rating END DESC NULLS LAST,
    CASE WHEN @sort::text = 'rating' AND @reverse::bool THEN i.rating END ASC NULLS LAST,
    CASE WHEN @sort::text = 'imdbRating' AND NOT @reverse::bool THEN i.imdb_rating END DESC NULLS LAST,
    CASE WHEN @sort::text = 'imdbRating' AND @reverse::bool THEN i.imdb_rating END ASC NULLS LAST,
    CASE WHEN @sort::text = 'watched' AND NOT @reverse::bool THEN ls.at END DESC NULLS LAST,
    CASE WHEN @sort::text = 'watched' AND @reverse::bool THEN ls.at END ASC NULLS LAST,
    CASE WHEN @sort::text = 'release' AND NOT @reverse::bool THEN coalesce(i.release_date, make_date(i.year, 12, 31)) END ASC NULLS LAST,
    CASE WHEN @sort::text = 'release' AND @reverse::bool THEN coalesce(i.release_date, make_date(i.year, 12, 31)) END DESC NULLS LAST,
    CASE WHEN @sort::text = 'duration' AND NOT @reverse::bool THEN coalesce(d.seconds, i.runtime_minutes * 60) END ASC NULLS LAST,
    CASE WHEN @sort::text = 'duration' AND @reverse::bool THEN coalesce(d.seconds, i.runtime_minutes * 60) END DESC NULLS LAST,
    i.sort_title, i.id
LIMIT @lim OFFSET @off;

-- name: ListKindItems :many
-- Top-level entries of every library of one kind readable by the caller, optionally narrowed to one library.
WITH libs AS (
    SELECT l.id FROM libraries l
    WHERE l.kind = @kind
      AND (sqlc.narg('library_id')::uuid IS NULL OR l.id = sqlc.narg('library_id')::uuid)
      AND (@is_admin::bool OR NOT l.restricted
           OR EXISTS (SELECT 1 FROM library_access a WHERE a.library_id = l.id AND a.user_id = @user_id))
),
visible AS (
    SELECT DISTINCT COALESCE(p.parent_id, x.parent_id, x.id) AS root_id
    FROM media_files f
    JOIN items x ON x.id = f.item_id
    JOIN libs ON libs.id = x.library_id
    LEFT JOIN items p ON p.id = x.parent_id
    WHERE f.missing_since IS NULL
      AND ((@filters::jsonb->>'resolution') IS NULL OR media_resolution(f.streams) = @filters::jsonb->>'resolution')
      AND ((@filters::jsonb->>'audio') IS NULL OR (@filters::jsonb->>'audio') = ANY(media_audio_formats(f.streams)))
),
unwatched AS (
    SELECT sn.parent_id AS series_id, count(DISTINCT x.id)::int AS n
    FROM media_files f
    JOIN items x ON x.id = f.item_id AND x.kind = 'episode'
    JOIN libs ON libs.id = x.library_id
    JOIN items sn ON sn.id = x.parent_id
    LEFT JOIN playback_progress pr ON pr.item_id = x.id AND pr.user_id = @user_id
    WHERE f.missing_since IS NULL AND pr.watched IS NOT TRUE
    GROUP BY sn.parent_id
),
-- Last time the user played anything of an entry (itself or an episode), for the "watched" sort.
last_seen AS (
    SELECT COALESCE(p.parent_id, x.parent_id, x.id) AS root_id, max(pr.updated_at)::timestamptz AS at
    FROM playback_progress pr
    JOIN items x ON x.id = pr.item_id
    JOIN libs ON libs.id = x.library_id
    LEFT JOIN items p ON p.id = x.parent_id
    WHERE pr.user_id = @user_id
    GROUP BY 1
),
-- Playing time of an entry, for the "duration" sort: its longest version, added up over the episodes of a series.
-- Always read: peers report it to the origin, which merges and sorts their cards.
durations AS (
    SELECT root_id, sum(seconds)::double precision AS seconds FROM (
        SELECT COALESCE(p.parent_id, x.parent_id, x.id) AS root_id, max(f.duration_seconds) AS seconds
        FROM media_files f
        JOIN items x ON x.id = f.item_id
        JOIN libs ON libs.id = x.library_id
        LEFT JOIN items p ON p.id = x.parent_id
        WHERE f.missing_since IS NULL
        GROUP BY 1, x.id
    ) per_item
    GROUP BY root_id
)
SELECT i.id, i.kind, i.title, i.sort_title, i.year, i.poster_path, i.thumb_path, i.rating, i.imdb_rating, i.match_status,
       i.tmdb_id, i.metadata_language, i.release_date, i.created_at, ls.at AS watched_on,
       d.seconds AS file_seconds, i.runtime_minutes,
       (SELECT count(*) FROM items e JOIN items s ON e.parent_id = s.id WHERE s.parent_id = i.id)::int AS episode_count,
       COALESCE(u.n, 0)::int AS unwatched_count,
       COALESCE(pw.watched, false) AS watched,
       count(*) OVER ()::int AS total
FROM items i
JOIN libs ON libs.id = i.library_id
LEFT JOIN unwatched u ON u.series_id = i.id
LEFT JOIN playback_progress pw ON pw.item_id = i.id AND pw.user_id = @user_id
LEFT JOIN last_seen ls ON ls.root_id = i.id
LEFT JOIN durations d ON d.root_id = i.id
WHERE i.parent_id IS NULL
  AND (@query::text = '' OR search_fold(i.title) ILIKE search_fold(@query) OR search_fold(i.original_title) ILIKE search_fold(@query))
  AND ((@filters::jsonb->>'unidentified') IS NULL OR i.match_status = 'unmatched')
  AND ((@filters::jsonb->>'yearMin') IS NULL OR i.year >= (@filters::jsonb->>'yearMin')::integer)
  AND ((@filters::jsonb->>'yearMax') IS NULL OR i.year <= (@filters::jsonb->>'yearMax')::integer)
  AND ((@filters::jsonb->>'ratingMin') IS NULL OR i.rating >= (@filters::jsonb->>'ratingMin')::real)
  AND ((@filters::jsonb->>'votesMin') IS NULL OR i.vote_count >= (@filters::jsonb->>'votesMin')::integer)
  AND ((@filters::jsonb->>'runtimeMin') IS NULL OR (i.kind = 'movie' AND i.runtime_minutes >= (@filters::jsonb->>'runtimeMin')::integer))
  AND ((@filters::jsonb->>'runtimeMax') IS NULL OR (i.kind = 'movie' AND i.runtime_minutes <= (@filters::jsonb->>'runtimeMax')::integer))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'genres'), 0) = 0 OR i.genre_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'genres')))
  AND NOT (i.genre_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'excludeGenres')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'actors'), 0) = 0 OR i.actor_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'actors')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'creators'), 0) = 0 OR i.creator_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'creators')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'keywords'), 0) = 0 OR i.keyword_ids && ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'keywords')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'languages'), 0) = 0 OR i.original_language = ANY(ARRAY(SELECT value FROM jsonb_array_elements_text(@filters::jsonb->'languages'))))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'countries'), 0) = 0 OR i.countries && ARRAY(SELECT value FROM jsonb_array_elements_text(@filters::jsonb->'countries')))
  AND (coalesce(jsonb_array_length(@filters::jsonb->'tmdbCollections'), 0) = 0 OR i.tmdb_collection_id = ANY(ARRAY(SELECT value::integer FROM jsonb_array_elements_text(@filters::jsonb->'tmdbCollections'))))
  AND i.id IN (SELECT root_id FROM visible)
ORDER BY
    CASE WHEN @sort::text = 'year' THEN i.year END DESC NULLS LAST,
    CASE WHEN @sort::text = 'added' THEN i.created_at END DESC,
    CASE WHEN @sort::text = 'rating' THEN i.rating END DESC NULLS LAST,
    CASE WHEN @sort::text = 'imdbRating' THEN i.imdb_rating END DESC NULLS LAST,
    CASE WHEN @sort::text = 'watched' THEN ls.at END DESC NULLS LAST,
    CASE WHEN @sort::text = 'release' THEN coalesce(i.release_date, make_date(i.year, 12, 31)) END ASC NULLS LAST,
    CASE WHEN @sort::text = 'duration' THEN coalesce(d.seconds, i.runtime_minutes * 60) END ASC NULLS LAST,
    i.sort_title, i.id
LIMIT @lim OFFSET @off;

-- name: ListVisibleTitlesByTMDB :many
-- Top-level items of one kind and TMDB ID readable by the caller, across every library.
WITH libs AS (
    SELECT l.id FROM libraries l
    WHERE (@is_admin::bool OR NOT l.restricted
           OR EXISTS (SELECT 1 FROM library_access a WHERE a.library_id = l.id AND a.user_id = @user_id))
),
visible AS (
    SELECT DISTINCT COALESCE(p.parent_id, x.parent_id, x.id) AS root_id
    FROM media_files f
    JOIN items x ON x.id = f.item_id
    JOIN libs ON libs.id = x.library_id
    LEFT JOIN items p ON p.id = x.parent_id
    WHERE f.missing_since IS NULL
)
SELECT i.id, i.title
FROM items i
JOIN libs ON libs.id = i.library_id
WHERE i.parent_id IS NULL
  AND i.kind = @item_kind
  AND i.tmdb_id = @tmdb_id
  AND i.id IN (SELECT root_id FROM visible)
ORDER BY i.id;

-- name: ListChildItems :many
SELECT i.id, i.kind, i.title, i.overview, i.year, i.release_date, i.runtime_minutes, i.rating,
       i.poster_path, i.thumb_path, i.season_number, i.episode_number, i.episode_number_end,
       (SELECT count(*) FROM items c WHERE c.parent_id = i.id)::int AS child_count,
       COALESCE(p.watched, false) AS watched,
       COALESCE(p.position_seconds, 0)::float8 AS position_seconds,
       (SELECT count(*) FROM items e
         WHERE e.parent_id = i.id AND e.kind = 'episode'
           AND EXISTS (SELECT 1 FROM media_files f WHERE f.item_id = e.id AND f.missing_since IS NULL)
           AND NOT EXISTS (SELECT 1 FROM playback_progress q WHERE q.item_id = e.id AND q.user_id = @user_id AND q.watched))::int AS unwatched_count
FROM items i
LEFT JOIN playback_progress p ON p.item_id = i.id AND p.user_id = @user_id
WHERE i.parent_id = @parent_id
ORDER BY i.season_number NULLS LAST, i.episode_number NULLS LAST, i.sort_title, i.id;

-- name: GetPlaybackFile :one
SELECT f.id, f.path, f.size, f.duration_seconds, f.streams, f.item_id, f.library_id,
       coalesce(i.title, '')::text AS title, coalesce(f.container, '')::text AS container, f.bitrate
FROM media_files f
LEFT JOIN items i ON i.id = f.item_id
WHERE f.id = $1 AND f.missing_since IS NULL AND f.probe_error IS NULL;

-- name: ListItemTreeFilePaths :many
-- Paths of the files held by an item and everything below it (seasons, episodes).
-- Only exposed to local admins (see itemFolder in internal/api/catalog.go).
WITH RECURSIVE tree AS (
    SELECT root.id FROM items root WHERE root.id = @item_id
    UNION ALL
    SELECT i.id FROM items i JOIN tree t ON i.parent_id = t.id
)
SELECT f.path
FROM media_files f
JOIN tree t ON t.id = f.item_id
WHERE f.missing_since IS NULL;

-- name: ListItemFiles :many
-- The path is only exposed to local admins (see versions in internal/api/catalog.go).
SELECT id, item_id, path, size, duration_seconds, container, streams, edition, probe_error
FROM media_files
WHERE item_id = ANY(@item_ids::uuid[]) AND missing_since IS NULL
ORDER BY size DESC;
