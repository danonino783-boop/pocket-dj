import re, sys, time, html as html_lib
sys.path.insert(0, 'scripts')
import fix_last as f

html = f.fetch_html("1990年の音楽")
# 総合シングルセクションの最初の500文字を表示
idx = html.find('総合シングル')
if idx >= 0:
    snippet = html[idx:idx+1500]
    print(snippet[:1000])
