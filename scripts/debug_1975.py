import re, html as html_lib, sys, time
sys.path.insert(0, 'scripts')
import fix_1972_1975 as f

html = f.fetch_html("1975年の音楽")
sections = f.get_all_sections(html)
for heading, content in sections:
    if 'ランキング' in heading or 'シングル' in heading:
        clean = re.sub(r'<[^>]+>', '', content)
        clean = html_lib.unescape(re.sub(r'\s+', ' ', clean)).strip()
        print("=== {} ===".format(heading))
        print(clean[:300])
        print()
