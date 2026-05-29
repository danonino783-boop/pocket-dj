import sys, time, re
sys.path.insert(0, 'scripts')
import scrape_music_years as s

for year in [2006, 2016, 2021]:
    title = str(year) + "年の音楽"
    extract = s.fetch_extract(title)
    if not extract:
        print(str(year) + "年: ページなし"); continue

    # ランキング section の raw テキストを確認
    text = extract
    text = re.sub(r"<h[1-6][^>]*>(.*?)</h[1-6]>", r"\n##SECTION## \1\n", text, flags=re.DOTALL)
    text = re.sub(r"<li>", "\n- ", text)
    text = re.sub(r"</li>", "", text)
    text = re.sub(r"<p[^>]*>", "\n##P## ", text)
    text = re.sub(r"</p>", "\n", text)
    text = re.sub(r"<[^>]+>", "", text)
    text = re.sub(r"\[\d+\]", "", text)
    text = re.sub(r"[ \t]+", " ", text)
    lines = [l.strip() for l in text.splitlines() if l.strip()]

    # ランキングセクション付近の行を表示
    in_ranking = False
    count = 0
    for line in lines:
        if line.startswith("##SECTION##"):
            sec = line.replace("##SECTION##", "").strip().lower()
            was_ranking = in_ranking
            in_ranking = any(k in sec for k in ("top50", "top25", "top10", "シングル年間", "邦楽年間", "総合シングル", "邦楽シングル"))
            if was_ranking and not in_ranking:
                break
            if in_ranking:
                print(str(year) + "年 ランキングセクション: " + line)
                count = 0
        elif in_ranking and line.startswith("- ") and count < 5:
            print("  " + repr(line[:80]))
            count += 1

    # できごとセクション確認
    in_events = False
    ev_count = 0
    for line in lines:
        if line.startswith("##SECTION##"):
            sec = line.replace("##SECTION##", "").strip()
            in_events = any(k in sec for k in ("概要", "できごと", "動向")) or re.match(r"^\d+月$", sec) is not None
            if in_events:
                print(str(year) + "年 eventsセクション: " + line)
        elif in_events and ev_count < 3:
            if line.startswith("- ") or line.startswith("##P## "):
                print("  " + repr(line[:80]))
                ev_count += 1

    time.sleep(3)
