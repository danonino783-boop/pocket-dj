import re, sys, time
sys.path.insert(0, 'scripts')
import fix_final as f

for year in [1972, 1975]:
    html = f.fetch_html("{}年の音楽".format(year))
    if not html:
        print("{}年: 取得失敗".format(year)); continue
    # 全セクション見出し
    parts = re.split(r'<h[23][^>]*>(.*?)</h[23]>', html, flags=re.DOTALL)
    headings = parts[1::2]
    clean_h = [re.sub(r'<[^>]+>', '', h).strip() for h in headings]
    print("{}年 セクション: {}".format(year, clean_h[:15]))
    # 最初の数行のテキスト（ランキングっぽい部分）
    idx = html.find('1位')
    if idx >= 0:
        snippet = re.sub(r'<[^>]+>', '', html[max(0,idx-30):idx+200])
        print("  「1位」付近: " + snippet[:150].replace('\n','|'))
    time.sleep(2)
