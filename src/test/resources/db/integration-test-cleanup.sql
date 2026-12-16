-- Truncates every table the test data or the application writes to; add new ones here.
-- MariaDB refuses to truncate a table a foreign key refers to, so foreign key checks are off meanwhile. The setting
-- belongs to the session, which goes back to the application's pool, so it is turned on again at the end.

SET
FOREIGN_KEY_CHECKS = 0;

TRUNCATE TABLE user_group_assignment;
TRUNCATE TABLE group_permission_assignment;
TRUNCATE TABLE user_group;
TRUNCATE TABLE leaderboard_rating;
TRUNCATE TABLE friends_and_foes;
TRUNCATE TABLE avatars;
TRUNCATE TABLE clan_membership;
TRUNCATE TABLE clan;
TRUNCATE TABLE login;
TRUNCATE TABLE avatars_list;

SET
FOREIGN_KEY_CHECKS = 1;
