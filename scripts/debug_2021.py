import sys, re
sys.path.insert(0, 'scripts')
import scrape_music_years as s

extract = s.fetch_extract("2021年の音楽")
headings = s.get_section_headings(extract)
print("2021年全セクション(" + str(len(headings)) + "件):")
for i, h in enumerate(headings):
    print("  " + str(i) + ": " + h)
