#!/usr/bin/env python3
"""
plotter.py - Interactive Plotly Visualization Generator for IDD Census Data

Reads raw Census JSON (ACS S1810) from an input file and generates
interactive Plotly HTML visualizations:
  1. US choropleth map showing population with cognitive difficulty by state
  2. Top 10 states bar chart by cognitive difficulty count

Usage:
    python plotter.py <path_to_census_json_file>

Output:
    Prints a combined HTML fragment to stdout containing both visualizations.
    Errors are printed to stderr.
"""

import json
import sys
import time
import pandas as pd
import plotly.express as px
import plotly.graph_objects as go
import plotly.io as pio

# Unique suffix for div IDs to prevent Plotly.js state conflicts across requests
_UID = str(int(time.time() * 1000))

# ─── State FIPS to two-letter abbreviation mapping ──────────────────────────
FIPS_TO_STATE = {
    "01": "AL", "02": "AK", "04": "AZ", "05": "AR", "06": "CA",
    "08": "CO", "09": "CT", "10": "DE", "11": "DC", "12": "FL",
    "13": "GA", "15": "HI", "16": "ID", "17": "IL", "18": "IN",
    "19": "IA", "20": "KS", "21": "KY", "22": "LA", "23": "ME",
    "24": "MD", "25": "MA", "26": "MI", "27": "MN", "28": "MS",
    "29": "MO", "30": "MT", "31": "NE", "32": "NV", "33": "NH",
    "34": "NJ", "35": "NM", "36": "NY", "37": "NC", "38": "ND",
    "39": "OH", "40": "OK", "41": "OR", "42": "PA", "44": "RI",
    "45": "SC", "46": "SD", "47": "TN", "48": "TX", "49": "UT",
    "50": "VT", "51": "VA", "53": "WA", "54": "WV", "55": "WI",
    "56": "WY", "72": "PR",
}

# ─── Human-readable column name mapping ─────────────────────────────────────
COLUMN_RENAME = {
    "NAME": "Name",
    "state": "State FIPS",
    "county": "County FIPS",
    "S1810_C01_004E": "Population with Cognitive Difficulty",
    "S1810_C03_004E": "Percent with Cognitive Difficulty",
}


def load_census_data(filepath: str) -> pd.DataFrame:
    """
    Load Census JSON from file and convert to a pandas DataFrame.

    Handles multiple input formats because Gemini may pass data in different ways:
      1. Raw 2D array: [["NAME",...],["Alabama",...],...]
      2. String-escaped JSON: "[[\"NAME\",...],...]"  (double-parse needed)
      3. Wrapper object: {"status":"success","censusData":[...]}
      4. Wrapper with string value: {"censusData":"[[...]...]"}
    """
    with open(filepath, "r") as f:
        content = f.read()

    # Strip whitespace AND null bytes (Gemini/Spring may append trailing chars)
    content = content.strip().strip('\x00')

    print(f"DEBUG: Input file size: {len(content)} chars", file=sys.stderr)
    print(f"DEBUG: Input preview (first 300 chars): {content[:300]}", file=sys.stderr)
    print(f"DEBUG: Last 20 chars (repr): {repr(content[-20:])}", file=sys.stderr)

    # Try to parse the content as JSON using raw_decode to handle trailing data
    try:
        decoder = json.JSONDecoder()
        raw, end_idx = decoder.raw_decode(content)
        trailing = content[end_idx:].strip()
        if trailing:
            print(f"DEBUG: Ignored {len(trailing)} trailing chars after JSON: {repr(trailing[:50])}", file=sys.stderr)
    except json.JSONDecodeError as e:
        print(f"DEBUG: Initial JSON parse failed: {e}", file=sys.stderr)
        # Maybe the content is a bare string that needs unescaping
        try:
            # Try stripping surrounding quotes if present
            if content.startswith('"') and content.endswith('"'):
                unquoted = json.loads(content)  # This parses the JSON string
                raw = json.loads(unquoted) if isinstance(unquoted, str) else unquoted
            else:
                raise
        except (json.JSONDecodeError, TypeError):
            raise ValueError(f"Cannot parse input as JSON. First 200 chars: {content[:200]}")

    # Now extract the 2D array from whatever format we got
    census_array = _extract_census_array(raw)

    if not isinstance(census_array, list) or len(census_array) < 2:
        raise ValueError(
            f"Invalid Census data format: expected a 2D array with at least 2 rows, "
            f"got {type(census_array).__name__} with length {len(census_array) if isinstance(census_array, list) else 'N/A'}"
        )

    headers = census_array[0]
    data = census_array[1:]

    print(f"DEBUG: Parsed {len(data)} data rows with headers: {headers}", file=sys.stderr)

    df = pd.DataFrame(data, columns=headers)

    # Detect if this is county-level data (has 'county' column)
    is_county_data = 'county' in df.columns
    print(f"DEBUG: Data type: {'county' if is_county_data else 'state'}-level", file=sys.stderr)

    # Rename columns to human-readable names
    rename_map = {k: v for k, v in COLUMN_RENAME.items() if k in df.columns}
    df.rename(columns=rename_map, inplace=True)

    # Convert numeric fields safely
    if "Population with Cognitive Difficulty" in df.columns:
        df["Population with Cognitive Difficulty"] = pd.to_numeric(
            df["Population with Cognitive Difficulty"], errors="coerce"
        )

    if "Percent with Cognitive Difficulty" in df.columns:
        df["Percent with Cognitive Difficulty"] = pd.to_numeric(
            df["Percent with Cognitive Difficulty"], errors="coerce"
        )

    # Convert FIPS codes to two-letter state abbreviations (state data only)
    if "State FIPS" in df.columns:
        df["State Abbr"] = df["State FIPS"].map(FIPS_TO_STATE)
    elif not is_county_data:
        raise ValueError("Census data missing 'state' (FIPS code) column")

    # For state-level data: remove rows with missing abbreviations
    if "State Abbr" in df.columns:
        df = df.dropna(subset=["State Abbr"])

    # Remove rows with missing population data
    df = df.dropna(subset=["Population with Cognitive Difficulty"])

    return df, is_county_data


def _extract_census_array(raw):
    """
    Extract the Census 2D array from various wrapper formats.

    Handles:
      - Direct 2D array: [["NAME",...], ...]
      - Object wrapper: {"censusData": [...]} or {"status":"success","censusData":[...]}
      - String value: {"censusData": "[[\"NAME\",...],...]"}  (needs double-parse)
    """
    # Case 1: Already a list (raw 2D array)
    if isinstance(raw, list):
        return raw

    # Case 2: Dict wrapper — look for known keys
    if isinstance(raw, dict):
        for key in ["censusData", "data", "census_data"]:
            if key in raw:
                value = raw[key]
                # If the value is a string, try to parse it as JSON
                if isinstance(value, str):
                    try:
                        parsed = json.loads(value)
                        print(f"DEBUG: Extracted '{key}' from wrapper (string -> parsed JSON)", file=sys.stderr)
                        return parsed
                    except json.JSONDecodeError:
                        print(f"DEBUG: '{key}' value is a string but not valid JSON", file=sys.stderr)
                        return value
                else:
                    print(f"DEBUG: Extracted '{key}' from wrapper (direct value)", file=sys.stderr)
                    return value

    # Case 3: If raw is a string, try to parse it
    if isinstance(raw, str):
        try:
            return json.loads(raw)
        except json.JSONDecodeError:
            pass

    raise ValueError(
        f"Cannot extract Census array from input. Type: {type(raw).__name__}, "
        f"Preview: {str(raw)[:200]}"
    )


def create_choropleth(df: pd.DataFrame) -> str:
    """
    Create a US choropleth map showing population with cognitive difficulty by state.
    Returns the Plotly HTML div string (without full page wrapper).

    Uses go.Choropleth with explicit .tolist() data to ensure plain JSON arrays.
    """
    # Use 'Name' column (renamed from 'NAME')
    name_col = 'Name' if 'Name' in df.columns else 'State'
    hover_text = []
    for _, row in df.iterrows():
        text = f"<b>{row[name_col]}</b><br>Population: {row['Population with Cognitive Difficulty']:,.0f}"
        if 'Percent with Cognitive Difficulty' in df.columns and pd.notna(row.get('Percent with Cognitive Difficulty')):
            text += f"<br>Rate: {row['Percent with Cognitive Difficulty']:.1f}%"
        hover_text.append(text)

    fig = go.Figure(data=go.Choropleth(
        locations=df['State Abbr'].tolist(),
        z=df['Population with Cognitive Difficulty'].tolist(),
        locationmode='USA-states',
        colorscale='Viridis',
        colorbar_title='Population',
        colorbar_tickformat=',',
        hovertext=hover_text,
        hoverinfo='text',
    ))

    fig.update_layout(
        title_text='Population with Cognitive Difficulty by State (ACS S1810)',
        template='plotly_white',
        paper_bgcolor='#ffffff',
        plot_bgcolor='#ffffff',
        geo=dict(
            scope='usa',
            bgcolor='#ffffff',
            lakecolor='#d4e6f1',
            landcolor='#f0f4f8',
        ),
        margin=dict(l=0, r=0, t=50, b=0),
        title_font=dict(size=16, color='#2c5282'),
        height=500,
    )

    return pio.to_html(fig, full_html=False, include_plotlyjs=False, div_id=f'choropleth-{_UID}')


def create_bar_chart(df: pd.DataFrame, top_n: int = 10, title_suffix: str = "") -> str:
    """
    Create a Top N bar chart by cognitive difficulty population count.
    Returns the Plotly HTML div string (without full page wrapper).

    Uses go.Bar with explicit .tolist() data to ensure plain JSON arrays.
    """
    # Use 'Name' column (renamed from 'NAME')
    name_col = 'Name' if 'Name' in df.columns else 'State'

    top = df.nlargest(top_n, 'Population with Cognitive Difficulty').sort_values(
        'Population with Cognitive Difficulty', ascending=True
    )

    pop_values = top['Population with Cognitive Difficulty'].tolist()
    names = top[name_col].tolist()
    text_labels = [f"{v:,.0f}" for v in pop_values]

    chart_title = f'Top {top_n} {title_suffix} by Population with Cognitive Difficulty'

    fig = go.Figure(data=go.Bar(
        x=pop_values,
        y=names,
        orientation='h',
        text=text_labels,
        textposition='outside',
        textfont=dict(color='#171c1f', size=11),
        marker=dict(
            color=pop_values,
            colorscale='Blues',
        ),
    ))

    fig.update_layout(
        title_text=chart_title,
        template='plotly_white',
        paper_bgcolor='#ffffff',
        plot_bgcolor='#ffffff',
        margin=dict(l=0, r=80, t=50, b=40),
        showlegend=False,
        title_font=dict(size=16, color='#2c5282'),
        xaxis=dict(tickformat=','),
        height=500,
    )

    return pio.to_html(fig, full_html=False, include_plotlyjs=False, div_id=f'bar-{_UID}')


def main():
    if len(sys.argv) < 2:
        print("Usage: python plotter.py <path_to_census_json_file>", file=sys.stderr)
        sys.exit(1)

    input_path = sys.argv[1]

    try:
        df, is_county_data = load_census_data(input_path)
    except FileNotFoundError:
        print(f"Error: Input file not found: {input_path}", file=sys.stderr)
        sys.exit(1)
    except json.JSONDecodeError as e:
        print(f"Error: Invalid JSON in input file: {e}", file=sys.stderr)
        sys.exit(1)
    except ValueError as e:
        print(f"Error: Data processing failed: {e}", file=sys.stderr)
        sys.exit(1)

    try:
        if is_county_data:
            # County data: show top 20 counties bar chart (no choropleth for counties)
            bar_html = create_bar_chart(df, top_n=20, title_suffix="Counties")
            combined_html = f"""<div style="display:flex;flex-wrap:wrap;gap:16px;">
    <div style="flex:1;min-width:300px;background:#f0f4f8;border-radius:8px;padding:16px;border:1px solid #c3c6d0;">
        {bar_html}
    </div>
</div>"""
        else:
            # State data: choropleth map + top 10 bar chart side by side
            choropleth_html = create_choropleth(df)
            bar_html = create_bar_chart(df, top_n=10, title_suffix="States")
            combined_html = f"""<div style="display:flex;flex-wrap:wrap;gap:16px;">
    <div style="flex:1;min-width:400px;background:#f0f4f8;border-radius:8px;padding:16px;border:1px solid #c3c6d0;">
        {choropleth_html}
    </div>
    <div style="flex:1;min-width:400px;background:#f0f4f8;border-radius:8px;padding:16px;border:1px solid #c3c6d0;">
        {bar_html}
    </div>
</div>"""
    except Exception as e:
        print(f"Error: Plotly visualization generation failed: {e}", file=sys.stderr)
        sys.exit(1)

    # Output the combined HTML to stdout
    print(combined_html)


if __name__ == "__main__":
    main()

