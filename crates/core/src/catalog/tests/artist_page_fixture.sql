CREATE TEMP TABLE seeded AS
SELECT i, library, prefix, plugin,
    printf('a0000000-0000-4000-8000-%012x', i) AS recording,
    printf('b0000000-0000-4000-8000-%012x', i) AS observation,
    printf('c0000000-0000-4000-8000-%012x', i / 10) AS album,
    CASE plugin WHEN 0 THEN printf('d0000000-0000-4000-8000-%012x', i) END AS source,
    CASE plugin WHEN 1 THEN printf('e0000000-0000-4000-8000-%012x', i) END AS binding,
    prefix || ' ' || (i / 20 % artists) AS album_artist,
    prefix || ' ' || ((i / 20 + (i % 10 = 3)) % artists) AS artist,
    prefix || ' ' || ((i / 20 + 2) % artists) AS other,
    CASE i % 3 WHEN 0 THEN 'song ' ELSE 'Song ' END || (i * 37 % 50) AS title,
    1000 * (i % 4 + 1) AS duration
FROM seed;

INSERT INTO releases(id, library_id, title, artist, identity_key)
SELECT DISTINCT album, library, 'Album ' || (i / 10 * 7 % 11), album_artist, album FROM seeded;
INSERT INTO recordings(id, library_id, release_id, title, artist, duration_ms, initial_file_checksum,
    metadata_source_id, metadata_observation_id, metadata_binding_id)
SELECT recording, library, album, title, artist, duration, recording, source, observation, binding FROM seeded;
INSERT INTO sources(id, recording_id, provider, provider_id, ready)
SELECT source, recording, 'fixture', source, i % 6 <> 5 FROM seeded WHERE plugin = 0;
INSERT INTO provider_items(id, installation_id, provider_recording_id, recording_id, role, evidence)
SELECT binding, prefix, recording, recording, 'primary', 'provider_identity' FROM seeded WHERE plugin = 1;
INSERT INTO metadata_observations(id, source_id, recording_id, release_id, provider, origin, title, artist,
    duration_ms, track_number, tags, provider_binding_id)
SELECT observation, source, recording, album, CASE plugin WHEN 1 THEN 'plugin' ELSE 'fixture' END,
    CASE plugin WHEN 1 THEN 'provider_response' ELSE 'file_inspection' END, title, artist, duration, i % 10 + 1,
    json_object('date', json_object('value', 1990 + i / 10 % 7)), binding FROM seeded;
INSERT INTO source_metadata(source_id, release_id, title, artist, duration_ms, track_number, observation_id)
SELECT source, album, title, artist, duration, i % 10 + 1, observation FROM seeded WHERE plugin = 0;

INSERT INTO recording_credit_observations(observation_id, recording_id, credit_label, credit_key)
SELECT observation, recording, CASE i % 10 WHEN 7 THEN artist || ' & ' || other ELSE artist END,
    CASE i % 10 WHEN 7 THEN lower(min(artist, other) || char(31) || max(artist, other)) ELSE lower(artist) END
FROM seeded WHERE i % 10 IN (4, 7);
INSERT INTO recording_credited_artist_observations(observation_id, position, recording_id, name, role)
SELECT observation, 0, recording, artist, 'main' FROM seeded WHERE i % 10 IN (4, 7)
UNION ALL SELECT observation, 1, recording, other, 'main' FROM seeded WHERE i % 10 = 7
UNION ALL SELECT observation, 1, recording, other, 'featured' FROM seeded WHERE i % 20 = 4
UNION ALL SELECT observation, 1, recording, prefix || ' guest', 'featured' FROM seeded WHERE i % 200 = 14;

DROP TABLE seeded;
DROP TABLE seed;
