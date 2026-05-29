"""
Wikipedia「YYYY年の音楽」を全年分スクレイピングして
app/src/main/assets/music_year_data.json に出力するスクリプト。

対象: 1970年〜(当年-1年)
実行: python scripts/scrape_music_years.py
"""

import json, re, time, datetime
from pathlib import Path

import requests
from requests.adapters import HTTPAdapter
from urllib3.util.retry import Retry

BASE_URL = "https://ja.wikipedia.org/w/api.php"
OUT_PATH = Path(__file__).parent.parent / "app" / "src" / "main" / "assets" / "music_year_data.json"
DELAY_SEC = 2.0

# シングルランキングとして採用するセクション名キーワード
RANKING_INCLUDE = (
    "シングル年間", "邦楽年間", "オリコン年間", "総合年間",
    "年間シングルTOP", "年間ランキング",
    "総合シングル上位", "日本の総合シングル",
    "Billboard Japan Hot 100", "Billboard JAPAN Hot 100",
    "合算シングル 年間",
    "年間TOP50", "年間TOP25",
)
# 停止キーワード（これに一致したらランキング収集を終了）
RANKING_STOP = ("インディーズ", "アルバム", "artists", "アーティスト", "配信", "カラオケ", "ビデオ", "デビュー作")
# 中立サブセクション（ランキング収集中でもin_rankingを維持するキーワード）
RANKING_NEUTRAL = ("シングル", "アルバム以外")

# できごとセクション名キーワード
EVENTS_INCLUDE = ("概要", "できごと", "動向", "出来事", "詳細")
# 月セクション（1月〜12月）
MONTH_RE = re.compile(r"^\d{1,2}月$")


def make_session():
    session = requests.Session()
    retry = Retry(total=3, backoff_factor=3, status_forcelist=[500, 502, 503, 504])
    session.mount("https://", HTTPAdapter(max_retries=retry))
    session.headers["User-Agent"] = "PocketDJ/1.0 (scrape script; contact: taketoc3@gmail.com)"
    return session

SESSION = make_session()


def fetch_extract(title):
    params = {
        "action": "query", "prop": "extracts|pageprops",
        "ppprop": "disambiguation", "titles": title,
        "format": "json", "utf8": "1",
    }
    for attempt in range(4):
        resp = SESSION.get(BASE_URL, params=params, timeout=15)
        if resp.status_code == 429:
            wait = 15 * (attempt + 1)
            print("    429 - {}秒待機".format(wait))
            time.sleep(wait)
            continue
        resp.raise_for_status()
        data = resp.json()
        break
    else:
        return None
    pages = data.get("query", {}).get("pages", {})
    for page in pages.values():
        if "missing" in page:
            return None
        if page.get("pageprops", {}).get("disambiguation") is not None:
            return None
        extract = page.get("extract", "")
        return extract if extract else None
    return None


def get_section_headings(extract):
    headings = re.findall(r"<h[1-6][^>]*>(.*?)</h[1-6]>", extract, re.DOTALL)
    return [re.sub(r"<[^>]+>", "", h).strip() for h in headings]


def extract_to_lines(extract):
    text = extract
    text = re.sub(r"<h[1-6][^>]*>(.*?)</h[1-6]>", r"\n##SECTION## \1\n", text, flags=re.DOTALL)
    text = re.sub(r"<li>", "\n- ", text)
    text = re.sub(r"</li>", "", text)
    text = re.sub(r"<p[^>]*>", "\n##P## ", text)
    text = re.sub(r"</p>", "\n", text)
    text = re.sub(r"<[^>]+>", "", text)
    text = re.sub(r"\[\d+\]", "", text)
    text = re.sub(r"[ \t]+", " ", text)
    return [l.strip() for l in text.splitlines() if l.strip()]


def parse_music_year(year, extract):
    lines = extract_to_lines(extract)

    events = []
    ranking_items = []
    ranking_captured = False  # 最初の対象ランキングセクションのみ採用
    in_events = False
    in_ranking = False
    in_monthly = False  # 月別セクション内

    for line in lines:
        if line.startswith("##SECTION##"):
            sec = line.replace("##SECTION##", "").strip()
            sec_lower = sec.lower()

            # ランキングセクション判定
            # - RANKING_INCLUDE に一致 → 収集開始
            # - RANKING_STOP に一致 → 収集終了（ranking_captured=True）
            # - どちらにも一致しない「中立」セクション → in_ranking を維持
            if not ranking_captured:
                is_stop = any(k in sec_lower for k in RANKING_STOP)
                is_start = any(k in sec for k in RANKING_INCLUDE) and not is_stop
                if is_start:
                    if in_ranking and ranking_items:
                        # すでにアイテムを収集済みの状態で新しいランキングセクションが来た → 終了
                        ranking_captured = True
                        in_ranking = False
                    else:
                        in_ranking = True
                elif is_stop and in_ranking:
                    ranking_captured = True
                    in_ranking = False
                # 中立セクション（シングル・サブ見出し等）は in_ranking を維持

            # できごとセクション判定
            is_events_header = any(k in sec for k in EVENTS_INCLUDE)
            is_month = MONTH_RE.match(sec) is not None
            if is_events_header:
                in_events = True
                in_monthly = False
            elif is_month and in_events:
                in_monthly = True
            elif not is_month:
                if in_monthly:
                    in_events = False
                    in_monthly = False
            continue

        # ランキング行の収集
        if in_ranking and line.startswith("- "):
            ranking_items.append(line[2:].strip())

        # できごと行の収集
        if in_events and line.startswith("- "):
            raw = line[2:].strip()
            # "DD日 - テキスト" から日付部分を除去
            cleaned = re.sub(r"^\d+日\s*[-－]\s*", "", raw)
            # "YYYY年MM月DD日 - テキスト" 形式も除去
            cleaned = re.sub(r"^\d{4}年\d+月\d+日\s*[-－]\s*", "", cleaned)
            if len(cleaned) >= 10:
                events.append(cleaned)
        elif in_events and not in_monthly and line.startswith("##P## "):
            p = line[6:].strip()
            if len(p) >= 15 and not re.match(r"^(集計|※|出典|この項)", p):
                events.append(p)

    ranking = parse_ranking(ranking_items)
    return {
        "events": events,
        "ranking": [{"rank": r["rank"], "artist": r["artist"], "title": r["title"]} for r in ranking],
    }


def parse_ranking(items):
    # Pattern A: "1位 アーティスト：「曲名」"
    ul_colon = re.compile(r"(\d+)位\s*(.+?)[:：]「(.+?)」")
    # Pattern B: "1位 アーティスト -「曲名」"
    ul_dash = re.compile(r"(\d+)位\s*(.+?)\s*[-－]「(.+?)」")
    # Pattern C: "1位 アーティスト「曲名」"
    ul_direct = re.compile(r"(\d+)位\s*(.+?)「(.+?)」")
    # Pattern D (ol): "アーティスト「曲名」" （OLタグ→インデックス=順位）
    ol_re = re.compile(r"^(.+?)「(.+?)」")

    result = []
    for i, item in enumerate(items):
        m = ul_colon.search(item) or ul_dash.search(item) or ul_direct.search(item)
        if m:
            result.append({"rank": int(m.group(1)), "artist": m.group(2).strip(), "title": m.group(3).strip()})
        else:
            m2 = ol_re.search(item)
            if m2:
                result.append({"rank": i + 1, "artist": m2.group(1).strip(), "title": m2.group(2).strip()})
    return result


def main():
    current_year = datetime.date.today().year
    start_year = 1970
    end_year = current_year - 1

    OUT_PATH.parent.mkdir(parents=True, exist_ok=True)

    existing = {}
    if OUT_PATH.exists():
        with open(OUT_PATH, encoding="utf-8") as f:
            existing = json.load(f)
        print("既存データ読み込み: {}件".format(len(existing)))

    data = dict(existing)
    fetched = skipped = missing = 0
    years = list(range(start_year, end_year + 1))
    print("対象: {}〜{}年 ({}件)".format(start_year, end_year, len(years)))

    for year in years:
        key = str(year)
        if key in data:
            skipped += 1
            continue
        title = str(year) + "年の音楽"
        try:
            extract = fetch_extract(title)
            if extract is None:
                print("  {}年: ページなし".format(year))
                missing += 1
            else:
                parsed = parse_music_year(year, extract)
                data[key] = parsed
                fetched += 1
                print("  {}年: できごと{}件 ランキング{}件".format(
                    year, len(parsed["events"]), len(parsed["ranking"])))
        except Exception as e:
            print("  {}年: エラー - {}".format(year, e))
            missing += 1
        time.sleep(DELAY_SEC)

    sorted_data = {k: data[k] for k in sorted(data.keys(), key=int)}
    with open(OUT_PATH, "w", encoding="utf-8") as f:
        json.dump(sorted_data, f, ensure_ascii=False, indent=2)

    print("\n完了: 取得{}件 / スキップ{}件 / ページなし{}件".format(fetched, skipped, missing))
    print("出力: {}".format(OUT_PATH))
    print("ファイルサイズ: {:.1f} KB".format(OUT_PATH.stat().st_size / 1024))


if __name__ == "__main__":
    main()
