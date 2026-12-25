"""Check the rowboat pennant mapping from either side in model coordinates."""
import unittest

from rowboat import badge


class PennantTest(unittest.TestCase):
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
