#!/usr/bin/env python3
"""Prints the folders of a UPnP media server the way a control point sees them (SOAP Browse), to check what the D-pad test will find.
usage: browse.py http://HOST:PORT [depth]     (HOST:PORT from the description URL of the server; Gerbera: port 49152)"""
import sys, urllib.request, xml.etree.ElementTree as ET, re

def get(url, data=None, headers=None):
    opener = urllib.request.build_opener(urllib.request.ProxyHandler({}))      # a local server: no proxy
    return opener.open(urllib.request.Request(url, data=data, headers=headers or {}), timeout=20).read()

def control_url(base):
    root = ET.fromstring(get(base + '/description.xml'))
    for svc in root.iter('{urn:schemas-upnp-org:device-1-0}service'):
        if 'ContentDirectory' in svc.findtext('{urn:schemas-upnp-org:device-1-0}serviceType'):
            return base + svc.findtext('{urn:schemas-upnp-org:device-1-0}controlURL'), root.findtext('.//{urn:schemas-upnp-org:device-1-0}friendlyName')

def browse(ctl, object_id):
    body = ('<?xml version="1.0"?><s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>'
            '<u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"><ObjectID>%s</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter>'
            '<StartingIndex>0</StartingIndex><RequestedCount>500</RequestedCount><SortCriteria></SortCriteria></u:Browse></s:Body></s:Envelope>' % object_id).encode()
    out = get(ctl, body, {'Content-Type': 'text/xml; charset="utf-8"', 'SOAPAction': '"urn:schemas-upnp-org:service:ContentDirectory:1#Browse"'})
    result = ET.fromstring(out).find('.//Result').text
    didl = ET.fromstring(result)
    items = []
    for n in didl:
        items.append((n.get('id'), n.findtext('{http://purl.org/dc/elements/1.1/}title'), n.tag.endswith('container'), n.get('childCount')))
    return items

def walk(ctl, object_id, depth, indent=''):
    for oid, title, is_container, count in browse(ctl, object_id):
        print('%s%s%s' % (indent, title, ('/  (%s)' % count) if is_container else ''))
        if is_container and depth > 1:
            walk(ctl, oid, depth - 1, indent + '  ')

if __name__ == '__main__':
    base = sys.argv[1].rstrip('/'); depth = int(sys.argv[2]) if len(sys.argv) > 2 else 2
    ctl, name = control_url(base)
    print('server: %s' % name)
    walk(ctl, '0', depth)
