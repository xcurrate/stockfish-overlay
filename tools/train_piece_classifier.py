#!/usr/bin/env python3
"""Train a small TFLite chess-piece classifier from synthetic board images.

Piece SVGs are expected under:
    <pieces-dir>/<set>/wK.svg ... <pieces-dir>/<set>/bP.svg

The Lichess piece sets can be fetched from:
    https://raw.githubusercontent.com/lichess-org/lila/master/public/piece/<set>/<piece>.svg

The classifier is trained on the central part of each square (the same crop used
by the Android app) and outputs 13 classes: empty, white P/N/B/R/Q/K, black
p/n/b/r/q/k.  It is deliberately trained on many piece styles and board themes
so it can be corrected in the app's 8x8 editor when a theme is unusual.
"""
from __future__ import annotations

import argparse
import io
import math
import os
import random
import sys
from collections import Counter
from pathlib import Path

# Keras 3's TFLite conversion of BatchNormalization is broken in TF 2.16;
# use the legacy Keras 2 API (tf-keras) for training and conversion.
os.environ.setdefault("TF_USE_LEGACY_KERAS", "1")

import cairosvg
import chess
import numpy as np
from PIL import Image, ImageDraw, ImageEnhance, ImageFilter

CLASS_CHARS = ["", "P", "N", "B", "R", "Q", "K", "p", "n", "b", "r", "q", "k"]
CLASS_INDEX = {c: i for i, c in enumerate(CLASS_CHARS)}
NUM_CLASSES = len(CLASS_CHARS)

IMG_SIZE = 64
BOARD_SIZE = 1024
SQ = BOARD_SIZE // 8
# The Android app uses the same crop.  The full square keeps pieces that
# nearly fill their cell; the thin colour boundary at the edge is harmless.
MARGIN_FRAC = 0.0

TRAIN_SETS = [
    "cburnett", "merida", "alpha", "chessnut", "fantasy", "spatial",
    "fresca", "gioco", "leipzig", "maestro", "california", "cardinal",
    "tatiana", "icpieces", "kiwen-suwi", "mpchess",
    "caliente", "celtic", "chess7", "chessboart", "companion", "cooke",
    "disguised", "dubrovny", "firi", "governor", "kosal", "letter",
    "minimal-warmth", "papercut", "pirouetti", "pixel", "reillycraig",
    "rhosgfx", "riohacha", "shahi-ivory-brown", "shapes", "totoy", "xkcd",
]
# Common chess.com styles, downloaded as transparent PNGs. The URL pattern is
# https://images.chesscomfiles.com/chess-themes/pieces/<style>/150/<code>.png
CHESSCOM_SETS = [
    "neo", "classic", "wood", "glass", "gothic", "metal", "nature", "ocean",
    "sky", "tournament", "vintage", "club", "condal", "game_room", "icy_sea",
    "lolz", "maya", "modern", "book", "bubblegum", "dark", "dash", "graffiti",
    "light", "neo_wood", "newspaper", "space",
]
TRAIN_SETS = TRAIN_SETS + CHESSCOM_SETS

HELDOUT_SETS = ["staunty", "anarcandy", "horsey"]

THEMES = [
    ((240, 217, 181), (181, 136, 99), (49, 46, 43)),   # lichess brown
    ((238, 238, 210), (118, 150, 86), (40, 48, 38)),   # green
    ((222, 227, 230), (140, 162, 173), (35, 42, 48)),  # blue
    ((247, 247, 247), (176, 176, 176), (60, 60, 60)),  # gray
    ((255, 206, 158), (209, 139, 71), (70, 45, 30)),   # chess.com-like
    ((232, 208, 170), (169, 123, 80), (60, 42, 28)),   # wood
    ((235, 235, 235), (160, 160, 160), (50, 50, 50)),  # light gray
    ((250, 240, 230), (190, 150, 120), (75, 55, 40)),  # cream
    ((221, 232, 245), (120, 150, 190), (35, 45, 65)),  # slate blue
    ((245, 225, 200), (170, 120, 80), (55, 38, 25)),   # warm wood
]


def jitter(color: tuple[int, int, int], amount: int) -> tuple[int, int, int]:
    return tuple(max(0, min(255, c + random.randint(-amount, amount))) for c in color)


def render_piece_set(pieces_dir: Path, set_name: str) -> dict[str, Image.Image]:
    out: dict[str, Image.Image] = {}
    for color in "wb":
        for role in "KQRBNP":
            svg_path = pieces_dir / set_name / f"{color}{role}.svg"
            png_path = pieces_dir / set_name / f"{color}{role}.png"
            try:
                if svg_path.exists():
                    png = cairosvg.svg2png(
                        url=str(svg_path), output_width=256, output_height=256
                    )
                    piece = Image.open(io.BytesIO(png)).convert("RGBA")
                elif png_path.exists():
                    piece = Image.open(png_path).convert("RGBA")
                else:
                    continue
            except Exception:
                continue
            key = role if color == "w" else role.lower()
            alpha_bbox = piece.split()[3].getbbox()
            if alpha_bbox:
                piece = piece.crop(alpha_bbox)
            out[key] = piece
    if len(out) < 12:
        raise RuntimeError(f"piece set {set_name} incomplete: {sorted(out)}")
    return out


def load_piece_sets(pieces_dir: Path, sets: list[str]) -> dict[str, dict[str, Image.Image]]:
    result = {}
    for name in sets:
        print(f"loading pieces: {name}", flush=True)
        try:
            result[name] = render_piece_set(pieces_dir, name)
        except Exception as exc:
            print(f"skipping piece set {name}: {exc}", flush=True)
    return result


def random_grid(rng: random.Random) -> list[list[str | None]]:
    grid: list[list[str | None]] = [[None] * 8 for _ in range(8)]
    if rng.random() < 0.62:
        board = chess.Board()
        for _ in range(rng.randint(0, 80)):
            moves = list(board.legal_moves)
            if not moves:
                break
            board.push(rng.choice(moves))
        for square, piece in board.piece_map().items():
            row = 7 - chess.square_rank(square)
            col = chess.square_file(square)
            grid[row][col] = piece.symbol()
        return grid

    cells = list(range(64))
    rng.shuffle(cells)
    white_king = cells.pop()
    black_king = cells.pop()
    grid[white_king // 8][white_king % 8] = "K"
    grid[black_king // 8][black_king % 8] = "k"
    for white in (True, False):
        for _ in range(rng.randint(2, 11)):
            if not cells:
                break
            square = cells.pop()
            row, col = divmod(square, 8)
            role = rng.choice("PNBRQ")
            if role == "P" and (row == 0 or row == 7):
                continue
            grid[row][col] = role if white else role.lower()
    return grid


def draw_board(
    grid: list[list[str | None]],
    pieces: dict[str, Image.Image],
    rng: random.Random,
) -> Image.Image:
    light, dark, border = rng.choice(THEMES)
    light = jitter(light, 8)
    dark = jitter(dark, 8)
    border = jitter(border, 8)

    img = Image.new("RGBA", (BOARD_SIZE, BOARD_SIZE), (*border, 255))
    draw = ImageDraw.Draw(img)
    for row in range(8):
        for col in range(8):
            color = light if (row + col) % 2 == 0 else dark
            color = jitter(color, 5)
            draw.rectangle(
                [col * SQ, row * SQ, (col + 1) * SQ - 1, (row + 1) * SQ - 1],
                fill=(*color, 255),
            )

    overlay = Image.new("RGBA", (BOARD_SIZE, BOARD_SIZE), (0, 0, 0, 0))
    od = ImageDraw.Draw(overlay, "RGBA")

    if rng.random() < 0.55:
        for _ in range(rng.randint(1, 2)):
            row, col = rng.randrange(8), rng.randrange(8)
            od.rectangle(
                [col * SQ, row * SQ, (col + 1) * SQ - 1, (row + 1) * SQ - 1],
                fill=(255, 245, 120, 55),
            )

    if rng.random() < 0.28:
        kings = [
            (row, col)
            for row in range(8)
            for col in range(8)
            if grid[row][col] in ("K", "k")
        ]
        if kings:
            row, col = rng.choice(kings)
            for inset in range(0, 18, 4):
                od.ellipse(
                    [
                        col * SQ + inset,
                        row * SQ + inset,
                        (col + 1) * SQ - 1 - inset,
                        (row + 1) * SQ - 1 - inset,
                    ],
                    fill=(255, 40, 40, 28),
                )

    if rng.random() < 0.24:
        empties = [
            (row, col)
            for row in range(8)
            for col in range(8)
            if grid[row][col] is None
        ]
        rng.shuffle(empties)
        for row, col in empties[: rng.randint(1, 4)]:
            cx = col * SQ + SQ // 2
            cy = row * SQ + SQ // 2
            radius = int(SQ * rng.uniform(0.08, 0.15))
            od.ellipse(
                [cx - radius, cy - radius, cx + radius, cy + radius],
                fill=(0, 0, 0, rng.randint(40, 90)),
            )

    img = Image.alpha_composite(img, overlay)

    for row in range(8):
        for col in range(8):
            symbol = grid[row][col]
            if not symbol:
                continue
            piece = pieces.get(symbol)
            if piece is None:
                continue
            scale = rng.uniform(0.62, 0.84)
            target = max(8, int(SQ * scale))
            ratio = min(target / piece.width, target / piece.height)
            new_size = (
                max(1, int(piece.width * ratio)),
                max(1, int(piece.height * ratio)),
            )
            p = piece.resize(new_size, Image.BICUBIC)
            p = p.rotate(
                rng.uniform(-5.0, 5.0),
                resample=Image.BICUBIC,
                expand=True,
                fillcolor=(0, 0, 0, 0),
            )

            alpha = p.split()[3]
            shadow = Image.new("RGBA", p.size, (0, 0, 0, 0))
            shadow.putalpha(alpha.point(lambda a: int(a * 0.38)))
            shadow = shadow.filter(ImageFilter.GaussianBlur(rng.uniform(1.5, 4.5)))

            cx = col * SQ + SQ / 2 + rng.uniform(-0.02, 0.02) * SQ
            cy = row * SQ + SQ / 2 + rng.uniform(-0.02, 0.02) * SQ
            sx = int(cx - p.width / 2 + rng.uniform(1, 3))
            sy = int(cy - p.height / 2 + rng.uniform(1, 3))
            px = int(cx - p.width / 2)
            py = int(cy - p.height / 2)
            img.paste(shadow, (sx, sy), shadow)
            img.paste(p, (px, py), p)

    if rng.random() < 0.12:
        arrow = Image.new("RGBA", (BOARD_SIZE, BOARD_SIZE), (0, 0, 0, 0))
        ad = ImageDraw.Draw(arrow, "RGBA")
        r1, c1 = rng.randrange(8), rng.randrange(8)
        r2, c2 = rng.randrange(8), rng.randrange(8)
        x1, y1 = c1 * SQ + SQ // 2, r1 * SQ + SQ // 2
        x2, y2 = c2 * SQ + SQ // 2, r2 * SQ + SQ // 2
        color = rng.choice([(255, 140, 0, 110), (30, 144, 255, 110), (0, 180, 80, 110)])
        ad.line([x1, y1, x2, y2], fill=color, width=int(SQ * 0.07))
        angle = math.atan2(y2 - y1, x2 - x1)
        head = int(SQ * 0.18)
        ad.polygon(
            [
                (x2, y2),
                (
                    x2 - head * math.cos(angle - math.pi / 6),
                    y2 - head * math.sin(angle - math.pi / 6),
                ),
                (
                    x2 - head * math.cos(angle + math.pi / 6),
                    y2 - head * math.sin(angle + math.pi / 6),
                ),
            ],
            fill=color,
        )
        img = Image.alpha_composite(img, arrow)

    # Slight residual misalignment, as if the user's four corners are a bit off.
    angle = math.radians(rng.uniform(-1.5, 1.5))
    shear = rng.uniform(-0.012, 0.012)
    scale = rng.uniform(0.99, 1.01)
    a = math.cos(angle) * scale
    b = math.sin(angle) * scale + shear
    d = -math.sin(angle) * scale
    e = math.cos(angle) * scale
    cx = cy = BOARD_SIZE / 2
    c = cx - a * cx - b * cy
    f = cy - d * cx - e * cy
    img = img.transform(
        (BOARD_SIZE, BOARD_SIZE),
        Image.AFFINE,
        (a, b, c, d, e, f),
        resample=Image.BICUBIC,
        fillcolor=(*border, 255),
    )

    rgb = img.convert("RGB")
    if rng.random() < 0.5:
        rgb = rgb.filter(ImageFilter.GaussianBlur(rng.uniform(0.0, 0.8)))
    if rng.random() < 0.6:
        rgb = ImageEnhance.Brightness(rgb).enhance(rng.uniform(0.92, 1.08))
        rgb = ImageEnhance.Contrast(rgb).enhance(rng.uniform(0.90, 1.10))
        rgb = ImageEnhance.Color(rgb).enhance(rng.uniform(0.90, 1.10))
    if rng.random() < 0.45:
        arr = np.asarray(rgb, dtype=np.int16)
        noise = np.random.normal(0.0, rng.uniform(1.0, 5.0), arr.shape)
        rgb = Image.fromarray(np.clip(arr + noise, 0, 255).astype(np.uint8))
    if rng.random() < 0.45:
        buf = io.BytesIO()
        rgb.save(buf, format="JPEG", quality=rng.randint(70, 95))
        buf.seek(0)
        rgb = Image.open(buf).convert("RGB")
    return rgb


def extract_square(img: Image.Image, row: int, col: int) -> np.ndarray:
    margin = int(SQ * MARGIN_FRAC)
    box = (
        col * SQ + margin,
        row * SQ + margin,
        (col + 1) * SQ - margin,
        (row + 1) * SQ - margin,
    )
    square = img.crop(box).resize((IMG_SIZE, IMG_SIZE), Image.BILINEAR)
    return np.asarray(square, dtype=np.uint8)


def generate_split(
    name: str,
    piece_sets: list[str],
    pieces_by_set: dict[str, dict[str, Image.Image]],
    per_class: int,
    seed: int,
    max_boards: int = 12000,
) -> tuple[np.ndarray, np.ndarray]:
    rng = random.Random(seed)
    total = per_class * NUM_CLASSES
    images = np.empty((total, IMG_SIZE, IMG_SIZE, 3), dtype=np.uint8)
    labels = np.empty((total,), dtype=np.int32)
    counts = [0] * NUM_CLASSES

    boards = 0
    while min(counts) < per_class and boards < max_boards:
        grid = random_grid(rng)
        set_name = rng.choice(piece_sets)
        img = draw_board(grid, pieces_by_set[set_name], rng)
        cells = [(row, col) for row in range(8) for col in range(8)]
        rng.shuffle(cells)
        for row, col in cells:
            symbol = grid[row][col]
            label = CLASS_INDEX[symbol or ""]
            if counts[label] >= per_class:
                continue
            index = label * per_class + counts[label]
            images[index] = extract_square(img, row, col)
            labels[index] = label
            counts[label] += 1
            if min(counts) >= per_class:
                break
        boards += 1
        if boards % 100 == 0:
            print(
                f"{name}: {boards} boards, counts="
                + ",".join(str(c) for c in counts),
                flush=True,
            )

    if min(counts) < per_class:
        print(f"{name}: warning, only {counts} after {boards} boards", flush=True)

    order = np.random.RandomState(seed).permutation(total)
    return images[order], labels[order]


def make_model() -> "tf.keras.Model":
    import tensorflow as tf
    from tensorflow.keras import layers

    inputs = tf.keras.Input(shape=(IMG_SIZE, IMG_SIZE, 3), name="board_square")
    x = inputs
    for filters in (32, 64, 128, 128):
        x = layers.Conv2D(
            filters, 3, strides=2, padding="same", use_bias=True
        )(x)
        x = layers.Activation("relu")(x)
    x = layers.GlobalAveragePooling2D()(x)
    x = layers.Dropout(0.25)(x)
    outputs = layers.Dense(NUM_CLASSES, activation="softmax", name="piece")(x)
    return tf.keras.Model(inputs, outputs, name="chess_piece_classifier")


def augment(image, label):
    import tensorflow as tf

    image = tf.image.random_brightness(image, 0.15)
    image = tf.image.random_contrast(image, 0.85, 1.15)
    image = tf.image.random_saturation(image, 0.85, 1.15)
    image = tf.image.random_hue(image, 0.02)
    image = tf.image.resize_with_crop_or_pad(image, IMG_SIZE + 8, IMG_SIZE + 8)
    image = tf.image.random_crop(image, [IMG_SIZE, IMG_SIZE, 3])
    return image, label


def evaluate_tflite(model_bytes: bytes, images: np.ndarray, labels: np.ndarray) -> float:
    import tensorflow as tf

    interpreter = tf.lite.Interpreter(model_content=model_bytes)
    interpreter.allocate_tensors()
    input_index = interpreter.get_input_details()[0]["index"]
    output_index = interpreter.get_output_details()[0]["index"]
    correct = 0
    for image, label in zip(images, labels):
        batch = (image.astype(np.float32) / 255.0)[None, ...]
        interpreter.set_tensor(input_index, batch)
        interpreter.invoke()
        pred = int(np.argmax(interpreter.get_tensor(output_index)[0]))
        correct += int(pred == int(label))
    return correct / len(labels)


def save_sample_grid(
    images: np.ndarray,
    labels: np.ndarray,
    predictions: np.ndarray | None,
    path: Path,
) -> None:
    from PIL import ImageDraw, ImageFont

    cell = IMG_SIZE
    strip = 12
    cols, rows = 8, 8
    canvas = Image.new("RGB", (cols * cell, rows * (cell + strip)), "white")
    draw = ImageDraw.Draw(canvas)
    font = ImageFont.load_default()
    for i in range(min(64, len(images))):
        row, col = divmod(i, cols)
        top = row * (cell + strip)
        canvas.paste(Image.fromarray(images[i]), (col * cell, top))
        label = CLASS_CHARS[int(labels[i])] or "."
        if predictions is None:
            text = label
        else:
            pred = CLASS_CHARS[int(predictions[i])] or "."
            text = f"{label}>{pred}"
        draw.text((col * cell + 2, top + cell), text, fill="black", font=font)
    path.parent.mkdir(parents=True, exist_ok=True)
    canvas.save(path)


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--pieces-dir", default="third_party/pieces")
    parser.add_argument("--out", default="app/src/main/assets/chess_pieces.tflite")
    parser.add_argument("--train-per-class", type=int, default=2500)
    parser.add_argument("--val-per-class", type=int, default=400)
    parser.add_argument("--test-per-class", type=int, default=300)
    parser.add_argument("--epochs", type=int, default=25)
    parser.add_argument("--batch", type=int, default=128)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--sample-dir", default="/tmp/chess_samples")
    args = parser.parse_args()

    random.seed(args.seed)
    np.random.seed(args.seed)
    import tensorflow as tf

    tf.random.set_seed(args.seed)
    tf.config.threading.set_intra_op_parallelism_threads(4)
    tf.config.threading.set_inter_op_parallelism_threads(1)

    pieces_dir = Path(args.pieces_dir)
    all_sets = TRAIN_SETS + HELDOUT_SETS
    pieces_by_set = load_piece_sets(pieces_dir, all_sets)
    train_sets = [name for name in TRAIN_SETS if name in pieces_by_set]
    heldout_sets = [name for name in HELDOUT_SETS if name in pieces_by_set]
    print(
        f"using {len(train_sets)} train styles and {len(heldout_sets)} held-out styles",
        flush=True,
    )

    print("generating train split", flush=True)
    x_train, y_train = generate_split(
        "train", train_sets, pieces_by_set, args.train_per_class, args.seed + 1
    )
    print("generating val split", flush=True)
    x_val, y_val = generate_split(
        "val", train_sets, pieces_by_set, args.val_per_class, args.seed + 2
    )
    print("generating held-out-style test split", flush=True)
    x_test, y_test = generate_split(
        "test", heldout_sets, pieces_by_set, args.test_per_class, args.seed + 3
    )

    print("class counts train:", Counter(y_train.tolist()), flush=True)
    print("class counts val:  ", Counter(y_val.tolist()), flush=True)
    print("class counts test: ", Counter(y_test.tolist()), flush=True)

    save_sample_grid(x_test[:64], y_test[:64], None, Path(args.sample_dir) / "test_grid.png")

    x_train_f = x_train.astype(np.float32) / 255.0
    x_val_f = x_val.astype(np.float32) / 255.0
    y_train_c = tf.keras.utils.to_categorical(y_train, NUM_CLASSES)
    y_val_c = tf.keras.utils.to_categorical(y_val, NUM_CLASSES)

    train_ds = (
        tf.data.Dataset.from_tensor_slices((x_train_f, y_train_c))
        .shuffle(len(x_train_f), seed=args.seed)
        .map(augment, num_parallel_calls=tf.data.AUTOTUNE)
        .batch(args.batch)
        .prefetch(tf.data.AUTOTUNE)
    )
    val_ds = (
        tf.data.Dataset.from_tensor_slices((x_val_f, y_val_c))
        .batch(args.batch)
        .prefetch(tf.data.AUTOTUNE)
    )

    model = make_model()
    model.compile(
        optimizer=tf.keras.optimizers.Adam(1e-3),
        loss="categorical_crossentropy",
        metrics=["accuracy"],
    )
    model.summary()

    # Keras 3 + tf.data has issues with ModelCheckpoint/ReduceLROnPlateau in
    # this environment; EarlyStopping with restore_best_weights is enough.
    callbacks = [
        tf.keras.callbacks.EarlyStopping(
            patience=6, restore_best_weights=True, monitor="val_accuracy"
        ),
        tf.keras.callbacks.TerminateOnNaN(),
    ]
    model.fit(
        train_ds,
        validation_data=val_ds,
        epochs=args.epochs,
        callbacks=callbacks,
        verbose=2,
    )

    val_loss, val_acc = model.evaluate(val_ds, verbose=0)
    print(f"val accuracy: {val_acc:.4f}", flush=True)

    test_probs = model.predict(x_test.astype(np.float32) / 255.0, batch_size=256, verbose=0)
    test_pred = np.argmax(test_probs, axis=1)
    test_acc = float(np.mean(test_pred == y_test))
    print(f"held-out-style test accuracy: {test_acc:.4f}", flush=True)

    try:
        from sklearn.metrics import classification_report, confusion_matrix

        print(
            classification_report(
                y_test,
                test_pred,
                target_names=[c or "empty" for c in CLASS_CHARS],
                digits=4,
                zero_division=0,
            ),
            flush=True,
        )
        print(confusion_matrix(y_test, test_pred), flush=True)
    except Exception as exc:
        print(f"classification report failed: {exc}", flush=True)

    save_sample_grid(
        x_test[:64], y_test[:64], test_pred[:64], Path(args.sample_dir) / "test_predictions.png"
    )

    converter = tf.lite.TFLiteConverter.from_keras_model(model)
    converter.optimizations = [tf.lite.Optimize.DEFAULT]
    tflite_model = converter.convert()
    out_path = Path(args.out)
    out_path.parent.mkdir(parents=True, exist_ok=True)
    out_path.write_bytes(tflite_model)
    print(f"wrote {out_path} ({len(tflite_model)} bytes)", flush=True)

    tflite_acc = evaluate_tflite(tflite_model, x_test, y_test)
    print(f"tflite held-out-style accuracy: {tflite_acc:.4f}", flush=True)
    return 0


if __name__ == "__main__":
    sys.exit(main())
