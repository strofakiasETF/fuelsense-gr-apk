#!/usr/bin/env python3
"""
FuelSense GR — Automated Weekly Model Retrainer (v6, Net-of-Tax ECM + Rollover Clean + Huber IRLS Ridge)
Runs in GitHub Actions (no paid APIs, only numpy + stdlib).
Outputs: app/src/main/assets/model_params-v6.json
"""

import csv
import datetime as dt
import io
import json
import math
import os
import sys
import urllib.request
from typing import Dict, List, Tuple

import numpy as np

IMMED_CSV_URL = "https://raw.githubusercontent.com/iMEdD-Lab/fuel_prices_data/main/national/prices_of_petrol.csv"
OUT_PATH = os.path.join("app", "src", "main", "assets", "model_params-v6.json")

TAX_VAT = 0.24
TAX_EFK_EUR_L = 0.700

FEATURE_NAMES = [
    "ret_1d", "ret_3d", "ret_7d", "is_weekend",
    "brent_4td_pos_1d", "brent_4td_neg_1d",
    "brent_4td_pos_3d", "brent_4td_neg_3d",
    "brent_4td_pos_5d", "brent_4td_neg_5d",
    "brent_4td_pos_7d", "brent_4td_neg_7d",
    "brent_4td_pos_10d", "brent_4td_neg_10d",
    "rbob_4td_pos_1d", "rbob_4td_neg_1d",
    "rbob_4td_pos_3d", "rbob_4td_neg_3d",
    "rbob_4td_pos_5d", "rbob_4td_neg_5d",
    "rbob_4td_pos_7d", "rbob_4td_neg_7d",
    "rbob_4td_pos_10d", "rbob_4td_neg_10d",
    "ecm_gap_pos", "ecm_gap_neg", "ecm_gap_chg_3d",
    "fx_diff_5d", "crack_diff_5d",
    "mix_diff_2d", "mix_diff_4d", "mix_diff_7d",
]


def http_get(url: str, timeout: int = 20) -> str:
    req = urllib.request.Request(
        url,
        headers={
            "User-Agent": "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        },
    )
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        if resp.status < 200 or resp.status >= 300:
            raise RuntimeError(f"HTTP {resp.status} for {url}")
        return resp.read().decode("utf-8", errors="replace")


def fetch_yahoo_daily_close(symbol: str, range_str: str = "5y") -> Dict[dt.date, float]:
    url = f"https://query1.finance.yahoo.com/v8/finance/chart/{symbol}?range={range_str}&interval=1d"
    root = json.loads(http_get(url))
    res = root["chart"]["result"][0]
    timestamps = res["timestamp"]
    closes = res["indicators"]["quote"][0]["close"]
    out: Dict[dt.date, float] = {}
    for ts, v in zip(timestamps, closes):
        if v is None or not math.isfinite(v) or v <= 0.0:
            continue
        d = dt.datetime.fromtimestamp(int(ts), tz=dt.timezone.utc).date()
        out[d] = float(v)
    return out


def fetch_greece_retail_daily() -> Dict[dt.date, float]:
    text = http_get(IMMED_CSV_URL)
    rows = list(csv.reader(io.StringIO(text)))
    if len(rows) < 300:
        raise RuntimeError(f"Insufficient iMEdD CSV rows: {len(rows)}")
    header = [c.strip().lower() for c in rows[0]]
    date_idx = next((i for i, h in enumerate(header) if "date" in h), 0)
    u95_idx = next((i for i, h in enumerate(header) if "95" in h and "100" not in h), 3)

    out: Dict[dt.date, float] = {}
    for parts in rows[1:]:
        if len(parts) <= max(date_idx, u95_idx):
            continue
        d_str = parts[date_idx].strip()
        p_str = parts[u95_idx].strip().replace(",", ".")
        try:
            p_val = float(p_str)
        except ValueError:
            continue
        if not (0.80 <= p_val <= 3.50):
            continue
        try:
            if len(d_str) == 8 and d_str[2] == "-":
                d = dt.datetime.strptime(d_str, "%d-%m-%y").date()
            else:
                d = dt.date.fromisoformat(d_str[:10])
        except ValueError:
            continue
        out[d] = p_val
    return out


def clean_futures_rollovers(
    dates: List[dt.date],
    brent_usd: List[float],
    rbob_usd: List[float],
) -> Tuple[List[float], List[float], List[dt.date]]:
    """
    Back-adjust artificial single-day futures rollover steps in RB=F and BZ=F.
    Exact same logic as ForecastEngine.kt.
    """
    n = len(dates)
    b = list(brent_usd)
    r = list(rbob_usd)
    roll_dates: List[dt.date] = []

    for i in range(1, n):
        dom = dates[i].day
        in_roll_window = (dom >= 24 or dom <= 4)
        if not in_roll_window:
            continue
        if b[i - 1] <= 0 or r[i - 1] <= 0 or b[i] <= 0 or r[i] <= 0:
            continue
        rb_ret = math.log(r[i] / r[i - 1])
        br_ret = math.log(b[i] / b[i - 1])

        # RBOB decoupled rollover jump (especially spring/autumn RVP grade switch)
        if abs(rb_ret) >= 0.055 and abs(rb_ret - br_ret) >= 0.045:
            # Expected continuous price based on Brent same-day move
            expected_r = r[i - 1] * math.exp(br_ret)
            ratio = r[i] / expected_r
            # Ratio back-adjust all prices prior to i so current price remains actual market level
            for j in range(i):
                r[j] *= ratio
            roll_dates.append(dates[i])
        elif abs(br_ret) >= 0.065 and abs(br_ret - rb_ret) >= 0.055:
            expected_b = b[i - 1] * math.exp(rb_ret)
            ratio = b[i] / expected_b
            for j in range(i):
                b[j] *= ratio
            roll_dates.append(dates[i])

    return b, r, roll_dates


def solve_ols3(x1: np.ndarray, x2: np.ndarray, y: np.ndarray, start: int, end: int) -> Tuple[float, float, float]:
    n = float(end - start)
    a = x1[start:end]
    b = x2[start:end]
    t = y[start:end]
    A = np.array([
        [n, np.sum(a), np.sum(b)],
        [np.sum(a), np.sum(a * a), np.sum(a * b)],
        [np.sum(b), np.sum(a * b), np.sum(b * b)],
    ], dtype=np.float64)
    rhs = np.array([np.sum(t), np.sum(a * t), np.sum(b * t)], dtype=np.float64)
    try:
        beta = np.linalg.solve(A, rhs)
        return float(beta[0]), float(beta[1]), float(beta[2])
    except np.linalg.LinAlgError:
        return float(np.mean(t)), 0.0, 0.0


def build_feature_dataset(
    retail_raw: Dict[dt.date, float],
    brent_raw: Dict[dt.date, float],
    rbob_raw: Dict[dt.date, float],
    fx_raw: Dict[dt.date, float],
) -> Tuple[List[dt.date], np.ndarray, np.ndarray, np.ndarray, List[dt.date]]:
    """
    Builds calendar-aligned daily series and 32-feature matrix X using Net-of-Tax ECM.
    Returns: (cal_dates, retail_gross, retail_net, X_all, roll_dates)
    """
    all_td = sorted(set(brent_raw.keys()) | set(rbob_raw.keys()) | set(fx_raw.keys()))
    td_dates: List[dt.date] = []
    td_b_usd: List[float] = []
    td_r_usd: List[float] = []
    td_fx: List[float] = []

    last_b = last_r = last_fx = None
    for d in all_td:
        if d in brent_raw:
            last_b = brent_raw[d]
        if d in rbob_raw:
            last_r = rbob_raw[d]
        if d in fx_raw:
            last_fx = fx_raw[d]
        if last_b is not None and last_r is not None and last_fx is not None:
            td_dates.append(d)
            td_b_usd.append(last_b)
            td_r_usd.append(last_r)
            td_fx.append(last_fx)

    td_b_usd_clean, td_r_usd_clean, roll_dates = clean_futures_rollovers(td_dates, td_b_usd, td_r_usd)

    td_b_eur = [b / (158.987 * fx) for b, fx in zip(td_b_usd_clean, td_fx)]
    td_r_eur = [r / (3.78541 * fx) for r, fx in zip(td_r_usd_clean, td_fx)]

    td_map: Dict[dt.date, Tuple[float, float, float, float, float]] = {}
    for i in range(3, len(td_dates)):
        b4 = (td_b_eur[i] + td_b_eur[i - 1] + td_b_eur[i - 2] + td_b_eur[i - 3]) / 4.0
        r4 = (td_r_eur[i] + td_r_eur[i - 1] + td_r_eur[i - 2] + td_r_eur[i - 3]) / 4.0
        m4 = 0.65 * r4 + 0.35 * b4
        crack = td_r_eur[i] - td_b_eur[i]
        td_map[td_dates[i]] = (b4, r4, m4, td_fx[i], crack)

    start_date = max(min(retail_raw.keys()), min(td_map.keys()))
    end_date = min(max(retail_raw.keys()), max(td_map.keys()))

    cal_dates: List[dt.date] = []
    ret_gross_list: List[float] = []
    b4_list: List[float] = []
    r4_list: List[float] = []
    m4_list: List[float] = []
    fx_list: List[float] = []
    cr_list: List[float] = []

    cur_ret = retail_raw[min(d for d in retail_raw if d >= start_date)]
    cur_td = td_map[min(d for d in td_map if d >= start_date)]

    d = start_date
    while d <= end_date:
        if d in retail_raw:
            cur_ret = retail_raw[d]
        if d in td_map:
            cur_td = td_map[d]
        cal_dates.append(d)
        ret_gross_list.append(cur_ret)
        b4_list.append(cur_td[0])
        r4_list.append(cur_td[1])
        m4_list.append(cur_td[2])
        fx_list.append(cur_td[3])
        cr_list.append(cur_td[4])
        d += dt.timedelta(days=1)

    ret_gross = np.array(ret_gross_list, dtype=np.float64)
    ret_net = (ret_gross / (1.0 + TAX_VAT)) - TAX_EFK_EUR_L
    b4 = np.array(b4_list, dtype=np.float64)
    r4 = np.array(r4_list, dtype=np.float64)
    m4 = np.array(m4_list, dtype=np.float64)
    fx = np.array(fx_list, dtype=np.float64)
    cr = np.array(cr_list, dtype=np.float64)

    n = len(cal_dates)
    ecm_gap = np.full(n, np.nan, dtype=np.float64)
    for idx in range(180, n):
        b0, b1, b2 = solve_ols3(b4, r4, ret_net, idx - 180, idx)
        ecm_gap[idx] = ret_net[idx] - (b0 + b1 * b4[idx] + b2 * r4[idx])

    X = np.full((n, len(FEATURE_NAMES)), np.nan, dtype=np.float64)
    for t in range(184, n):
        is_wknd = 1.0 if cal_dates[t].weekday() >= 5 else 0.0
        gap_now = ecm_gap[t]
        gap_prev3 = ecm_gap[t - 3]
        X[t] = [
            ret_net[t] - ret_net[t - 1],
            ret_net[t] - ret_net[t - 3],
            ret_net[t] - ret_net[t - 7],
            is_wknd,
            max(0.0, b4[t] - b4[t - 1]), min(0.0, b4[t] - b4[t - 1]),
            max(0.0, b4[t] - b4[t - 3]), min(0.0, b4[t] - b4[t - 3]),
            max(0.0, b4[t] - b4[t - 5]), min(0.0, b4[t] - b4[t - 5]),
            max(0.0, b4[t] - b4[t - 7]), min(0.0, b4[t] - b4[t - 7]),
            max(0.0, b4[t] - b4[t - 10]), min(0.0, b4[t] - b4[t - 10]),
            max(0.0, r4[t] - r4[t - 1]), min(0.0, r4[t] - r4[t - 1]),
            max(0.0, r4[t] - r4[t - 3]), min(0.0, r4[t] - r4[t - 3]),
            max(0.0, r4[t] - r4[t - 5]), min(0.0, r4[t] - r4[t - 5]),
            max(0.0, r4[t] - r4[t - 7]), min(0.0, r4[t] - r4[t - 7]),
            max(0.0, r4[t] - r4[t - 10]), min(0.0, r4[t] - r4[t - 10]),
            max(0.0, gap_now), min(0.0, gap_now), gap_now - gap_prev3,
            fx[t] - fx[t - 5],
            cr[t] - cr[t - 5],
            m4[t] - m4[t - 2],
            m4[t] - m4[t - 4],
            m4[t] - m4[t - 7],
        ]

    return cal_dates, ret_gross, ret_net, X, roll_dates


def fit_huber_ridge(X: np.ndarray, y: np.ndarray, alpha: float, n_iter: int = 12) -> Tuple[np.ndarray, np.ndarray, float, np.ndarray]:
    """
    Standardizes X (with z clipped to [-3.5, 3.5] to match inference) and fits Huber IRLS Ridge regression.
    """
    mean = np.mean(X, axis=0)
    scale = np.std(X, axis=0)
    scale = np.where(scale < 1e-9, 1.0, scale)
    Z = np.clip((X - mean) / scale, -3.5, 3.5)

    n, p = Z.shape
    Zd = np.hstack([np.ones((n, 1), dtype=np.float64), Z])
    reg = np.diag([0.0] + [alpha] * p)

    w = np.ones(n, dtype=np.float64)
    beta = np.zeros(p + 1, dtype=np.float64)
    for _ in range(n_iter):
        Zw = Zd * w[:, None]
        A = Zw.T @ Zd + reg
        rhs = Zw.T @ y
        beta = np.linalg.solve(A, rhs)
        resid = y - Zd @ beta
        mad = np.median(np.abs(resid - np.median(resid))) * 1.4826
        delta = max(1.345 * mad, 1e-4)
        abs_r = np.abs(resid)
        w = np.where(abs_r <= delta, 1.0, delta / abs_r)

    return mean, scale, float(beta[0]), beta[1:]


def predict_huber_ridge(X: np.ndarray, mean: np.ndarray, scale: np.ndarray, intercept: float, coef: np.ndarray) -> np.ndarray:
    Z = np.clip((X - mean) / scale, -3.5, 3.5)
    return intercept + Z @ coef


def train_and_evaluate(
    cal_dates: List[dt.date],
    ret_gross: np.ndarray,
    ret_net: np.ndarray,
    X: np.ndarray,
    roll_dates: List[dt.date],
) -> dict:
    n = len(cal_dates)
    valid_start = 185
    if n - valid_start < 400:
        raise RuntimeError(f"Insufficient valid history days: {n - valid_start}")

    alphas = [5.0, 15.0, 30.0, 50.0, 100.0, 150.0, 250.0]
    horizons_out = {}

    for h in [1, 2, 3, 5, 7, 10]:
        # Target is net-of-tax delta (converted back to gross pump EUR/L via * (1 + TAX_VAT))
        idx_end = n - h
        X_h = X[valid_start:idx_end]
        y_net_h = ret_net[valid_start + h:idx_end + h] - ret_net[valid_start:idx_end]
        y_gross_h = ret_gross[valid_start + h:idx_end + h] - ret_gross[valid_start:idx_end]
        dates_h = cal_dates[valid_start:idx_end]

        total = len(y_net_h)
        test_days = min(365, total // 3)
        split_start = total - test_days

        best_alpha = 50.0
        best_mae = float("inf")
        best_preds_gross = None

        # Walk-forward expanding window (refit every 14 days for speed & realism)
        for alpha in alphas:
            preds_gross = np.zeros(test_days, dtype=np.float64)
            step = 14
            for offset in range(0, test_days, step):
                tr_end = split_start + offset
                te_end = min(tr_end + step, total)
                m, s, b0, c = fit_huber_ridge(X_h[:tr_end], y_net_h[:tr_end], alpha)
                p_net = predict_huber_ridge(X_h[tr_end:te_end], m, s, b0, c)
                preds_gross[offset:offset + (te_end - tr_end)] = p_net * (1.0 + TAX_VAT)

            actual_gross = y_gross_h[split_start:]
            mae = float(np.mean(np.abs(actual_gross - preds_gross)))
            if mae < best_mae:
                best_mae = mae
                best_alpha = alpha
                best_preds_gross = preds_gross

        actual_gross = y_gross_h[split_start:]
        assert best_preds_gross is not None
        corr_r = float(np.corrcoef(actual_gross, best_preds_gross)[0, 1]) if np.std(best_preds_gross) > 1e-9 else 0.0

        # Directional accuracy on meaningful moves (>= 0.002 EUR/L actual or predicted)
        mask = (np.abs(actual_gross) >= 0.002) | (np.abs(best_preds_gross) >= 0.002)
        if np.sum(mask) > 0:
            dir_acc = float(np.mean(np.sign(actual_gross[mask]) == np.sign(best_preds_gross[mask])) * 100.0)
        else:
            dir_acc = 50.0

        # Final fit on all available data
        mean_f, scale_f, b0_f, coef_f = fit_huber_ridge(X_h, y_net_h, best_alpha)

        # Sanity guardrails (scaled by horizon)
        max_mae = 0.035 if h <= 5 else 0.060
        min_dir = 55.0 if h <= 5 else 50.0
        if best_mae > max_mae or dir_acc < min_dir:
            raise RuntimeError(f"Guardrail failed for +{h}d: MAE={best_mae:.5f}, DirAcc={dir_acc:.2f}%")

        horizons_out[f"+{h}d"] = {
            "best_model_backtest": "D_AECM_NetPreTax_HuberIRLS_v6",
            "test_days": int(test_days),
            "test_period": f"{dates_h[split_start].isoformat()} to {dates_h[-1].isoformat()}",
            "mae_eur_l": round(best_mae, 5),
            "corr_r": round(corr_r, 4),
            "dir_acc_pct": round(dir_acc, 2),
            "alpha": float(best_alpha),
            "intercept": float(b0_f),
            "features": FEATURE_NAMES,
            "scaler_mean": [float(v) for v in mean_f],
            "scaler_scale": [float(v) for v in scale_f],
            "coef": [float(v) for v in coef_f],
        }

    return {
        "version": "v6",
        "ecm_mode": "net_pretax",
        "tax_vat": TAX_VAT,
        "tax_efk_eur_l": TAX_EFK_EUR_L,
        "tank_liters": 30.0,
        "generated_from_last_date": cal_dates[-1].isoformat(),
        "last_retail_price_eur": round(float(ret_gross[-1]), 4),
        "last_net_pretax_eur": round(float(ret_net[-1]), 4),
        "rollovers_cleaned_count": len(roll_dates),
        "horizons": horizons_out,
    }


def self_test() -> None:
    """Offline synthetic verification of rollover cleaning, Net-of-Tax ECM, and walk-forward Huber Ridge."""
    rng = np.random.default_rng(42)
    n_days = 900
    start = dt.date(2024, 1, 1)
    dates = [start + dt.timedelta(days=i) for i in range(n_days)]

    brent_raw: Dict[dt.date, float] = {}
    rbob_raw: Dict[dt.date, float] = {}
    fx_raw: Dict[dt.date, float] = {}
    retail_raw: Dict[dt.date, float] = {}

    b = 80.0
    r = 2.40
    fx = 1.08
    net_ret = 0.78
    roll_injected = 0

    for i, d in enumerate(dates):
        if d.weekday() < 5:
            shock = rng.normal(0.0, 0.014)
            b *= math.exp(shock + rng.normal(0.0, 0.004))
            r *= math.exp(shock * 1.1 + rng.normal(0.0, 0.006))
            fx *= math.exp(rng.normal(0.0, 0.003))
            # Inject 2 artificial RBOB rollovers in March & September end-of-month
            if d.month in (3, 9) and d.day == 28:
                r *= 1.095 if d.month == 3 else 0.915
                roll_injected += 1
            brent_raw[d] = b
            rbob_raw[d] = r
            fx_raw[d] = fx
        # Simulate Greek retail following international EUR/L with 2-4 day lag + asymmetry
        b_eur = b / (158.987 * fx)
        r_eur = r / (3.78541 * fx)
        target_net = 0.28 + 0.35 * b_eur + 0.65 * r_eur
        gap = target_net - net_ret
        speed = 0.22 if gap > 0 else 0.14
        net_ret += speed * gap + rng.normal(0.0, 0.0015)
        retail_raw[d] = (net_ret + TAX_EFK_EUR_L) * (1.0 + TAX_VAT)

    cal_dates, ret_gross, ret_net, X, roll_dates = build_feature_dataset(retail_raw, brent_raw, rbob_raw, fx_raw)
    result = train_and_evaluate(cal_dates, ret_gross, ret_net, X, roll_dates)
    print(f"SELF-TEST OK: injected_rolls={roll_injected}, cleaned_rolls={len(roll_dates)}")
    for k, v in result["horizons"].items():
        print(f"  {k}: MAE={v['mae_eur_l']:.5f} EUR/L, r={v['corr_r']:.4f}, DirAcc={v['dir_acc_pct']:.2f}%, alpha={v['alpha']}")


def main() -> None:
    if "--self-test" in sys.argv:
        self_test()
        return

    print("Fetching iMEdD retail prices and Yahoo Finance futures (5y)...")
    retail_raw = fetch_greece_retail_daily()
    brent_raw = fetch_yahoo_daily_close("BZ=F", "5y")
    rbob_raw = fetch_yahoo_daily_close("RB=F", "5y")
    fx_raw = fetch_yahoo_daily_close("EURUSD=X", "5y")

    cal_dates, ret_gross, ret_net, X, roll_dates = build_feature_dataset(retail_raw, brent_raw, rbob_raw, fx_raw)
    print(f"Aligned {len(cal_dates)} calendar days ({cal_dates[0]} .. {cal_dates[-1]}), rollovers cleaned: {len(roll_dates)}")

    model_json = train_and_evaluate(cal_dates, ret_gross, ret_net, X, roll_dates)

    os.makedirs(os.path.dirname(OUT_PATH), exist_ok=True)
    with open(OUT_PATH, "w", encoding="utf-8") as f:
        json.dump(model_json, f, indent=2, ensure_ascii=False)
    print(f"Saved updated model to {OUT_PATH}")
    for k, v in model_json["horizons"].items():
        print(f"  {k}: MAE={v['mae_eur_l']:.5f} EUR/L, r={v['corr_r']:.4f}, DirAcc={v['dir_acc_pct']:.2f}%, alpha={v['alpha']}")


if __name__ == "__main__":
    main()
