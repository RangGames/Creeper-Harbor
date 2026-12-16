"""Regression checks for the animation format migration and loop boundary tangents."""
import unittest

import meimport


class PreviewMotionTest(unittest.TestCase):
    def test_preview_axes_depend_on_file_version(self):
        keys = [{"time": 0, "channel": channel, "data_points": [{"x": 4, "y": 90, "z": 6}]}
                for channel in ("position", "rotation")]
        animation = {"length": 1, "animators": {"bone": {"name": "body", "keyframes": keys}}}
        for version, sign in (("4.10", -1), ("5.0", 1)):
            with self.subTest(version=version):
                legacy = meimport.legacy_axes({"meta": {"format_version": version}})
                tracks, _ = meimport.sample(animation, {"body": "body"}, legacy=legacy)
                self.assertEqual(tracks["body"]["rotation"]["v"][:3], [4 * sign, 90 * sign, 6])
                self.assertEqual(tracks["body"]["position"]["v"][:3], [sign / 4, 90 / 16, 6 / 16])

    def test_repeating_curve_has_matching_endpoint_tangents(self):
        keys = [{"time": i, "interpolation": "catmullrom", "data_points": [{"x": x}]}
                for i, x in enumerate([0, 1, 0, -1, 0])]
        self.assertAlmostEqual(meimport.channel_value(keys, .5, loop=True)[0], .625)
        self.assertAlmostEqual(meimport.channel_value(keys, 3.5, loop=True)[0], -.625)


if __name__ == "__main__":
    unittest.main()
