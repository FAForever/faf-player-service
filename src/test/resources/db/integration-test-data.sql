-- IDs are fixed so tests can refer to them. When you add a table here, add it to integration-test-cleanup.sql too.

-- The URL is https://content.faforever.com/faf/avatars/<filename>
INSERT INTO avatars_list (id, filename, tooltip)
VALUES (1, 'avatar-one.png', 'Avatar one'),
       (2, 'avatar-two.png', 'Avatar two');

INSERT INTO login (id, login, password, email, avatar_id)
VALUES (1, 'test_player', 'not-a-real-password-hash', 'test_player@example.com', 1),
       (2, 'test_friend', 'not-a-real-password-hash', 'test_friend@example.com', NULL),
       (3, 'test_foe', 'not-a-real-password-hash', 'test_foe@example.com', NULL);

INSERT INTO clan (id, name, tag, founder_id, leader_id)
VALUES (1, 'Test Clan', 'TST', 1, 1);

INSERT INTO clan_membership (clan_id, player_id)
VALUES (1, 1);

INSERT INTO avatars (idUser, idAvatar, selected)
VALUES (1, 1, 1),
       (1, 2, 0);

INSERT INTO friends_and_foes (user_id, subject_id, status)
VALUES (1, 2, 'FRIEND'),
       (1, 3, 'FOE');

-- Leaderboard IDs are fixed by the migrations: 1 global
INSERT INTO leaderboard_rating (login_id, leaderboard_id, mean, deviation, total_games, won_games)
VALUES (1, 1, 1500, 100, 42, 21);

-- Group permission IDs are fixed by the migrations: 22 ADMIN_KICK_SERVER, 23 ADMIN_BROADCAST_MESSAGE
INSERT INTO user_group (id, technical_name, public, name_key)
VALUES (1, 'faf_moderators_global', 1, 'test.group.moderators');

INSERT INTO group_permission_assignment (group_id, permission_id)
VALUES (1, 22),
       (1, 23);

INSERT INTO user_group_assignment (user_id, group_id)
VALUES (1, 1);
