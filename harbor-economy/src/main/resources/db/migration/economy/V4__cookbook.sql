CREATE TABLE kitchen_recipe (
    uuid UUID NOT NULL,
    recipe VARCHAR(160) NOT NULL,
    cooked INT NOT NULL,
    best_stars TINYINT NOT NULL,
    PRIMARY KEY (uuid, recipe)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
