"""Network contract checks against permitted public subtitle searches; no playback bypass."""
import json
import requests
from urllib.request import urlopen

def candidates(rows):
    return sorted([r for r in rows if r.get('language') in ('ar', 'en') and r.get('format') == 'srt' and r.get('url', '').startswith('https://')], key=lambda r: r['language'] != 'ar')

fixture = [{'language':'ar', 'format':'srt', 'url':'https://example.test/raw?token=unchanged'}, {'language':'en','format':'srt','url':'https://example.test/en'}, {'language':'ar','format':'vtt','url':'https://example.test/no'}, {'language':'fr','format':'srt','url':'https://example.test/no'}]
rows = candidates(fixture)
assert len(rows) == 2
assert rows[0]['url'] == 'https://example.test/raw?token=unchanged'
assert rows[0]['language'] == 'ar' and rows[1]['language'] == 'en'
for query in ('id=tt0111161', 'id=tt0903747&season=1&episode=1'):
    response = requests.get('https://subtitles.vidy.st/search?' + query, timeout=30)
    response.raise_for_status()
    real = candidates(response.json())
    assert real, query
    assert all(r['format'] == 'srt' and r['language'] in ('ar', 'en') for r in real)
print('PASS: direct URLs preserved, SRT ar/en filtering, movie and episode API responses')
