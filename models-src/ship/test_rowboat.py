"""Check the rowboat pennant mapping from either side in model coordinates."""
import unittest

from fleet_flags import sail_badge
from rowboat import badge, wheel_rotation


class PennantTest(unittest.TestCase):
    def test_sail(self):
        panels = sail_badge()["elements"]
        for side in ("north", "south"):
            grid = [[None] * 34 for _ in range(24)]
            for cell in panels:
                face = cell["faces"][side]
                x, y, _ = cell["from"]
                X, Y, _ = cell["to"]
                for row in range(round(12-(Y-8)*2.5), round(12-(y-8)*2.5)):
                    for col in range(round(17+(x-8)*2.5), round(17+(X-8)*2.5)):
                        index = 33-col if side == "north" else col
                        self.assertIsNone(grid[row][index])
                        grid[row][index] = face.get("tintindex", -1)
            for y, row in enumerate(grid):
                self.assertEqual(row, [8*(y//3)+max(0, min(7, (x-5)//3)) for x in range(34)])

    def test_wheel_octants(self):
        import math
        for angle in range(-135, 181, 45):
            cube = {"from": [7,12,7], "to": [9,14,9], "faces": {"up": {}}}
            wheel_rotation(cube, angle)
            residual = cube.get("rotation", {}).get("angle", 0)
            self.assertLessEqual(abs(residual), 45)
            centre = [(a+b)/2-8 for a,b in zip(cube["from"], cube["to"])]
            theta = math.radians(residual)
            y, z = centre[1:]
            self.assertAlmostEqual(y*math.cos(theta)-z*math.sin(theta), 5*math.cos(math.radians(angle)))
            self.assertAlmostEqual(y*math.sin(theta)+z*math.cos(theta), 5*math.sin(math.radians(angle)))

    def test_edge_extension(self):
        for flat in (False, True):
            self.check_faces(flat)

    def check_faces(self, flat):
        for side in ("west", "east"):
            grid = [[None] * 12 for _ in range(8)]
            for cell in badge(flat)["elements"]:
                if flat:
                    self.assertEqual(cell["from"][0], cell["to"][0])
                    self.assertEqual(set(cell["faces"]), {"east", "west"})
                y = round((8 - cell["to"][1]) * 2.5)
                self.assertAlmostEqual(cell["to"][1] - cell["from"][1], 0.4)
                start = round((cell["from"][2] - 8) * 2.5)
                end = round((cell["to"][2] - 8) * 2.5)
                for x in range(start, end):
                    column = x if side == "west" else 11 - x
                    self.assertIsNone(grid[y][column])
                    grid[y][column] = cell["faces"][side]["tintindex"]
            for y, row in enumerate(grid):
                self.assertEqual(row, [8*y+i for i in (0, 0, 0, 1, 2, 3, 4, 5, 6, 7, 7, 7)])


if __name__ == "__main__":
    unittest.main()
