# Copyright (C) 2026 Tobias Schoene www.yaacc.de
# GPL-3.0-or-later, like the rest of YAACC.
"""Tests of the parts of cast_probe.py that need no network and no pychromecast:  python3 -s -m unittest test_cast_probe"""
import unittest

import cast_probe as p


class ParseTarget(unittest.TestCase):
    def test_host_only_uses_the_cast_port(self):
        self.assertEqual(p.parse_target("192.168.1.50"), ("192.168.1.50", 8009))

    def test_host_and_port(self):
        self.assertEqual(p.parse_target("192.168.1.50:8010"), ("192.168.1.50", 8010))

    def test_a_host_name(self):
        self.assertEqual(p.parse_target("tv.local:8009"), ("tv.local", 8009))

    def test_bad_port_is_refused(self):
        for bad in ("host:0", "host:70000", "host:abc", "host:", ":8009", ""):
            with self.assertRaises(ValueError, msg=bad):
                p.parse_target(bad)


class ParseActions(unittest.TestCase):
    def test_actions_are_sorted_by_time(self):
        got = p.parse_actions("stop@24,pause@6,resume@9")
        self.assertEqual(got, [(6.0, "pause", None), (9.0, "resume", None), (24.0, "stop", None)])

    def test_actions_with_a_value(self):
        got = p.parse_actions("seek:30@12,volume:0.3@15")
        self.assertEqual(got, [(12.0, "seek", 30.0), (15.0, "volume", 0.3)])

    def test_empty_text_is_no_action(self):
        self.assertEqual(p.parse_actions(""), [])
        self.assertEqual(p.parse_actions(None), [])

    def test_unknown_action_is_refused(self):
        with self.assertRaises(ValueError):
            p.parse_actions("dance@3")

    def test_missing_time_or_value_is_refused(self):
        for bad in ("pause", "seek@5", "seek:abc@5", "pause@x", "pause@-1", "volume:1.5@3", "volume:-0.1@3"):
            with self.assertRaises(ValueError, msg=bad):
                p.parse_actions(bad)

    def test_a_value_on_an_action_without_one_is_refused(self):
        with self.assertRaises(ValueError):
            p.parse_actions("pause:3@5")


class Describe(unittest.TestCase):
    def test_a_media_status_is_told_in_one_line(self):
        class Status:
            player_state = "PLAYING"
            current_time = 12.5
            duration = 200.0
            volume_level = 0.5
            volume_muted = False
            content_id = "http://x/a.mp3"
            idle_reason = None
        line = p.describe_media(Status())
        for part in ("PLAYING", "12.5", "200.0", "http://x/a.mp3"):
            self.assertIn(part, line)

    def test_no_status_yet(self):
        self.assertIn("no media status", p.describe_media(None))


if __name__ == "__main__":
    unittest.main()
