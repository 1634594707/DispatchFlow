#!/usr/bin/env python3
"""Regression checks for OSM direction and vehicle access semantics."""

import unittest
import xml.etree.ElementTree as ET

import osm_to_road_graph as road_graph


class OsmRoadDirectionTest(unittest.TestCase):
    def load_fixture(self, ways: str):
        xml = (
            '<osm version="0.6">'
            '<node id="1" lon="121.0700" lat="31.9600" />'
            '<node id="2" lon="121.0710" lat="31.9600" />'
            '<node id="3" lon="121.0720" lat="31.9600" />'
            f'{ways}'
            '</osm>'
        )
        return road_graph.load_root(ET.fromstring(xml))

    def test_reverse_oneway_reverses_osm_node_order(self):
        _, ways = self.load_fixture(
            '<way id="10"><nd ref="2"/><nd ref="1"/>'
            '<tag k="highway" v="residential"/><tag k="oneway" v="-1"/></way>'
        )

        self.assertEqual([("10", "residential", "yes", ["1", "2"])], ways)
        nodes, edges = road_graph.build_graph(
            {"1": (121.0700, 31.9600), "2": (121.0710, 31.9600)}, ways, 0
        )
        self.assertIn(("1", "2"), edges)
        self.assertNotIn(("2", "1"), edges)

    def test_roundabout_defaults_to_oneway(self):
        _, ways = self.load_fixture(
            '<way id="20"><nd ref="1"/><nd ref="2"/><nd ref="3"/>'
            '<tag k="highway" v="residential"/><tag k="junction" v="roundabout"/></way>'
        )

        self.assertEqual("yes", ways[0][2])

    def test_private_motor_vehicle_way_is_omitted(self):
        _, ways = self.load_fixture(
            '<way id="30"><nd ref="1"/><nd ref="2"/>'
            '<tag k="highway" v="service"/><tag k="motor_vehicle" v="private"/></way>'
        )

        self.assertEqual([], ways)


if __name__ == "__main__":
    unittest.main()
