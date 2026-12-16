/*
 *
 * Copyright (C) 2026 Tobias Schoene www.yaacc.de
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License
 * as published by the Free Software Foundation; either version 3
 * of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place - Suite 330, Boston, MA  02111-1307, USA.
 */
package de.yaacc.browser;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import javax.xml.parsers.DocumentBuilderFactory;

/**
 * The landscape layouts of the server list page and the card "Play from this device" (issue 350): the same views as portrait, but the footer lines
 * stand side by side in one row and the card is one row, so that the list keeps the height. Plain JVM: the resource files are read from the module
 * directory Gradle runs unit tests in.
 */
public class ServerListLandscapeLayoutTest {

    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    private static Element root(String path) throws Exception {
        File file = new File("src/main/res/" + path);
        assertTrue("missing " + file.getAbsolutePath(), file.isFile());
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        Document document = factory.newDocumentBuilder().parse(file);
        return document.getDocumentElement();
    }

    private static String attr(Element e, String name) {
        return e.getAttributeNS(ANDROID, name);
    }

    private static void ids(Node node, Set<String> out) {
        if (node instanceof Element) {
            String id = attr((Element) node, "id");
            if (!id.isEmpty()) {
                out.add(id.replace("@+id/", "").replace("@id/", ""));
            }
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            ids(children.item(i), out);
        }
    }

    private static Set<String> idsOf(String path) throws Exception {
        Set<String> out = new TreeSet<>();
        ids(root(path), out);
        return out;
    }

    private static Element byId(Element root, String id) {
        NodeList all = root.getElementsByTagName("*");
        for (int i = 0; i < all.getLength(); i++) {
            Element e = (Element) all.item(i);
            if (("@+id/" + id).equals(attr(e, "id"))) {
                return e;
            }
        }
        return null;
    }

    private static List<Element> children(Element e) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                out.add((Element) n);
            }
        }
        return out;
    }

    private static void sameViewsPlusTheFooterRow(String name) throws Exception {
        Set<String> portrait = idsOf("layout/" + name);
        Set<String> land = idsOf("layout-land/" + name);
        Set<String> expected = new TreeSet<>(portrait);
        if (!name.startsWith("browse_pick")) {
            expected.add("serverListFooterRow");
        }
        assertEquals("landscape declares the views of portrait (the code finds them by id)" + (name.startsWith("browse_pick") ? "" : ", and the footer row"),
                expected, land);
    }

    @Test
    public void theTopLevelPageDeclaresTheSameViewsInLandscape() throws Exception {
        sameViewsPlusTheFooterRow("fragment_server_root.xml");
    }

    @Test
    public void theClassicServerTabDeclaresTheSameViewsInLandscape() throws Exception {
        sameViewsPlusTheFooterRow("fragment_server_list.xml");
    }

    @Test
    public void thePickCardDeclaresTheSameViewsInLandscape() throws Exception {
        sameViewsPlusTheFooterRow("browse_pick_item.xml");
    }

    @Test
    public void theFooterOfTheTopLevelPageIsOneRowWithTheThreeLinesSideBySide() throws Exception {
        Element layout = root("layout-land/fragment_server_root.xml");
        Element row = byId(layout, "serverListFooterRow");
        assertNotNull(row);
        assertEquals("horizontal", attr(row, "orientation"));
        assertEquals("the row is a child of the page, below the list", layout, row.getParentNode());
        List<Element> lines = children(row);
        assertEquals(3, lines.size());
        for (Element line : lines) {
            assertEquals("each line takes its share of the width", "0dp", attr(line, "layout_width"));
            assertTrue(attr(line, "layout_weight").length() > 0);
        }
        assertEquals(byId(layout, "serverListSendspinRow"), lines.get(0));
        assertEquals(byId(layout, "serverListSnapcastClientRow"), lines.get(1));
        assertEquals("the UPnP server has the status icons and gets the widest share", byId(layout, "serverListLocalServerLabel").getParentNode(), lines.get(2));
        assertTrue(Float.parseFloat(attr(lines.get(2), "layout_weight")) > Float.parseFloat(attr(lines.get(0), "layout_weight")));
    }

    /**
     * The labels of the two switches are "Sendspin services" and "Snapcast services" (#354), about 150dp at 18sp; a row needs 12dp of padding, the switch (about 58dp) and
     * the gear (48dp) besides, so about 268dp. The UPnP server line needs about 330dp (label, switch, gear, three status icons). On a phone of 850dp the three need about 870dp, so
     * the shares are proportional to the need, about 1 : 1 : 1.25; a share of 1.6 for the server (the weight when the labels were one word) would leave the switch labels 20dp
     * short. Both landscape footers use the same weights.
     */
    @Test
    public void theFooterSharesAreProportionalToWhatTheLabelsNeed() throws Exception {
        for (String name : new String[]{"fragment_server_root.xml", "fragment_server_list.xml"}) {
            Element layout = root("layout-land/" + name);
            List<Element> parts = children(byId(layout, "serverListFooterRow"));
            float sendspin = Float.parseFloat(attr(parts.get(0), "layout_weight"));
            float snapcast = Float.parseFloat(attr(parts.get(1), "layout_weight"));
            float upnp = Float.parseFloat(attr(parts.get(2), "layout_weight"));
            assertEquals(name + ": the two switch rows have the same share", sendspin, snapcast, 0.0001f);
            assertTrue(name + ": the server is the widest", upnp > sendspin);
            assertTrue(name + ": but not so wide that the switch labels (two words now) are cut: " + upnp + " against " + sendspin, upnp <= 1.4f * sendspin);
        }
    }

    /**
     * The classic footer in landscape is two rows: the first is the footer row of the new layout in landscape (Sendspin, Snapcast and the UPnP server side by
     * side by weight, the server the widest), the second is the shutdown timer and the refresh button. Five parts in one row left the labels of the two
     * switches no room (#355 and #350: the rows came to the classic layout).
     */
    @Test
    public void theClassicFooterIsTwoRowsTheSwitchesAndTheServerThenTimerAndRefresh() throws Exception {
        Element layout = root("layout-land/fragment_server_list.xml");
        Element row = byId(layout, "serverListFooterRow");
        assertNotNull(row);
        assertEquals("horizontal", attr(row, "orientation"));
        assertEquals("the row is a child of the page, below the list", layout, row.getParentNode());
        List<Element> parts = children(row);
        assertEquals(3, parts.size());
        for (Element part : parts) {
            assertEquals("each part takes its share of the width", "0dp", attr(part, "layout_width"));
            assertTrue(attr(part, "layout_weight").length() > 0);
        }
        assertEquals(byId(layout, "serverListSendspinRow"), parts.get(0));
        assertEquals(byId(layout, "serverListSnapcastClientRow"), parts.get(1));
        assertEquals(byId(layout, "serverListLocalServerLabel").getParentNode(), parts.get(2));
        assertTrue("the UPnP server has the status icons and gets the widest share",
                Float.parseFloat(attr(parts.get(2), "layout_weight")) > Float.parseFloat(attr(parts.get(0), "layout_weight")));
        // the same weights as the footer row of the new layout in landscape
        Element newLayout = root("layout-land/fragment_server_root.xml");
        List<Element> newParts = children(byId(newLayout, "serverListFooterRow"));
        for (int i = 0; i < 3; i++) {
            assertEquals("part " + i + " has the weight of the new layout", attr(newParts.get(i), "layout_weight"), attr(parts.get(i), "layout_weight"));
        }
        // the switch rows are hidden until the code decides, like in the other layouts
        assertEquals("gone", attr(parts.get(0), "visibility"));
        assertEquals("gone", attr(parts.get(1), "visibility"));

        List<Element> page = children(layout);
        assertEquals("the page is the list, the first row and the second row", 3, page.size());
        assertEquals(row, page.get(1));
        Element second = page.get(2);
        assertEquals("horizontal", attr(second, "orientation"));
        List<Element> secondParts = children(second);
        assertEquals(2, secondParts.size());
        assertEquals(byId(layout, "serverListShutdownTimerLabel").getParentNode(), secondParts.get(0));
        assertEquals(byId(layout, "serverListRefreshButton"), secondParts.get(1));
    }

    @Test
    public void thePickCardIsOneRowWithIconTextAndTheFourButtons() throws Exception {
        Element layout = root("layout-land/browse_pick_item.xml");
        Element files = byId(layout, "browsePickFiles");
        Element row = (Element) files.getParentNode();
        assertEquals("horizontal", attr(row, "orientation"));
        for (String id : new String[]{"browsePickLiveAudio", "browsePickLiveVideo", "browsePickFiles", "browsePickFolder"}) {
            assertEquals(id + " is in the same row", row, byId(layout, id).getParentNode());
            assertEquals(id + " is 48dp wide", "48dp", attr(byId(layout, id), "layout_width"));
        }
        // icon, text, four buttons
        assertEquals(6, children(row).size());
    }
}
