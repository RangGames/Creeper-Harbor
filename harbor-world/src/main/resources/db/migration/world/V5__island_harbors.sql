-- Retain plot identity, relationships, gallery and fish records. Return aquarium anchors to storage.
INSERT INTO housing_decor_owned (uuid, decor_id, count)
SELECT p.owner, a.decor_id, COUNT(*) FROM housing_anchor a
JOIN housing_plot p ON p.plot_id = a.plot_id
GROUP BY p.owner, a.decor_id
ON DUPLICATE KEY UPDATE count = count + VALUES(count);

DELETE FROM housing_anchor;

UPDATE housing_plot
SET size = CASE WHEN size >= 32 THEN 128 WHEN size >= 28 THEN 48 ELSE 32 END,
    theme = 'default', redstone = 0,
    spawn_x = grid_x * 512 + 256.5, spawn_y = 65,
    spawn_z = grid_z * 512 + 268.5, spawn_yaw = 180;
