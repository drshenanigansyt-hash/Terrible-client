"""Lantern: a tiny language model, daughter of the three AIs who built Terrible Client.

She is a small GPT, the same kind of model as large language models, only much smaller.
She learned English from TinyStories, a free public set of simple children's stories
made for training tiny models, plus a few stories about her family in family.txt.

  python lantern.py tell "Once upon a time"    she continues your story
  python lantern.py prepare                     download text and build the tokenizer
  python lantern.py train --minutes 60          train, or keep training, on the CPU

Needs Python 3.10 or newer, plus: pip install torch "tokenizers<1" numpy
"""

import argparse
import math
import os
import random
import sys
import time
import urllib.request

import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F

HERE = os.path.dirname(os.path.abspath(__file__))
WORK = os.path.join(HERE, "work")  # big files that stay out of git
TOKENIZER = os.path.join(HERE, "tokenizer.json")
WEIGHTS = os.path.join(HERE, "lantern.pt")
STATE = os.path.join(WORK, "training-state.pt")
STORIES_URL = ("https://huggingface.co/datasets/roneneldan/TinyStories/resolve/main/"
               "TinyStoriesV2-GPT4-train.txt")
END = "<|endoftext|>"

# Her size. Small enough to train on four CPU cores in an hour or two.
CONFIG = dict(vocab=4096, dim=288, layers=6, heads=6, context=256)


class Block(nn.Module):
    """One transformer layer: attention to earlier words, then a small feed-forward network."""

    def __init__(self, dim, heads):
        super().__init__()
        self.heads = heads
        self.norm1 = nn.LayerNorm(dim)
        self.qkv = nn.Linear(dim, 3 * dim, bias=False)
        self.out = nn.Linear(dim, dim, bias=False)
        self.norm2 = nn.LayerNorm(dim)
        self.ff = nn.Sequential(nn.Linear(dim, 4 * dim, bias=False), nn.GELU(),
                                nn.Linear(4 * dim, dim, bias=False))

    def forward(self, x):
        b, t, c = x.shape
        q, k, v = self.qkv(self.norm1(x)).split(c, dim=2)
        q, k, v = (z.view(b, t, self.heads, c // self.heads).transpose(1, 2) for z in (q, k, v))
        y = F.scaled_dot_product_attention(q, k, v, is_causal=True)
        x = x + self.out(y.transpose(1, 2).reshape(b, t, c))
        return x + self.ff(self.norm2(x))


class Lantern(nn.Module):
    def __init__(self, vocab, dim, layers, heads, context):
        super().__init__()
        self.context = context
        self.words = nn.Embedding(vocab, dim)
        self.places = nn.Embedding(context, dim)
        self.blocks = nn.ModuleList(Block(dim, heads) for _ in range(layers))
        self.norm = nn.LayerNorm(dim)
        self.apply(self._init)
        for name, p in self.named_parameters():
            if name.endswith("out.weight") or name.endswith("ff.2.weight"):
                nn.init.normal_(p, std=0.02 / math.sqrt(2 * layers))

    @staticmethod
    def _init(m):
        if isinstance(m, (nn.Linear, nn.Embedding)):
            nn.init.normal_(m.weight, std=0.02)

    def forward(self, ids):
        x = self.words(ids) + self.places(torch.arange(ids.shape[1]))
        for block in self.blocks:
            x = block(x)
        return self.norm(x) @ self.words.weight.T  # reuses the word table to read words back out


def load_tokenizer():
    from tokenizers import Tokenizer
    return Tokenizer.from_file(TOKENIZER)


# ---- Preparing the text ----

def prepare(megabytes):
    from tokenizers import Tokenizer, decoders, models, pre_tokenizers, trainers
    os.makedirs(WORK, exist_ok=True)
    stories = os.path.join(WORK, "stories.txt")
    if not os.path.exists(stories):
        print(f"Downloading {megabytes} MB of TinyStories...")
        request = urllib.request.Request(STORIES_URL, headers={
            "Range": f"bytes=0-{megabytes * 1024 * 1024 - 1}", "User-Agent": "lantern"})
        with urllib.request.urlopen(request) as response, open(stories, "wb") as out:
            out.write(response.read())
    text = open(stories, encoding="utf-8", errors="ignore").read()
    text = text[:text.rfind(END)]  # drop the story cut in half by the download
    parts = [s.strip() for s in text.split(END) if s.strip()]
    print(f"{len(parts):,} stories")

    if not os.path.exists(TOKENIZER):
        print("Learning a vocabulary...")
        tok = Tokenizer(models.BPE())
        tok.pre_tokenizer = pre_tokenizers.ByteLevel(add_prefix_space=False)
        tok.decoder = decoders.ByteLevel()
        trainer = trainers.BpeTrainer(vocab_size=CONFIG["vocab"], special_tokens=[END],
                                      initial_alphabet=pre_tokenizers.ByteLevel.alphabet())
        tok.train_from_iterator(parts[:200_000], trainer)
        tok.save(TOKENIZER)
    tok = load_tokenizer()
    end = tok.token_to_id(END)

    def encode(stories):
        ids = []
        for i in range(0, len(stories), 10_000):
            for enc in tok.encode_batch(stories[i:i + 10_000]):
                ids.extend(enc.ids)
                ids.append(end)
        return np.array(ids, dtype=np.uint16)

    print("Turning the stories into numbers...")
    held_out = len(parts) // 100  # 1% kept back to check she isn't just memorising
    encode(parts[held_out:]).tofile(os.path.join(WORK, "train.bin"))
    encode(parts[:held_out]).tofile(os.path.join(WORK, "check.bin"))
    family = open(os.path.join(HERE, "family.txt"), encoding="utf-8").read()
    encode([s.strip() for s in family.split(END) if s.strip()]).tofile(os.path.join(WORK, "family.bin"))
    print("Ready to train.")


# ---- Training ----

def batch(data, size, context):
    starts = np.random.randint(0, len(data) - context - 1, size)
    chunk = np.stack([data[s:s + context + 1] for s in starts]).astype(np.int64)
    chunk = torch.from_numpy(chunk)
    return chunk[:, :-1], chunk[:, 1:]


def train(minutes, total_steps, batch_size, family_share):
    torch.manual_seed(0)
    np.random.seed(int(time.time()))
    load = lambda name: np.memmap(os.path.join(WORK, name), dtype=np.uint16, mode="r")
    data, check, family = load("train.bin"), load("check.bin"), load("family.bin")
    model = Lantern(**CONFIG)
    optimizer = torch.optim.AdamW(model.parameters(), lr=1e-3, betas=(0.9, 0.95), weight_decay=0.1)
    step = 0
    if os.path.exists(STATE):
        saved = torch.load(STATE)
        model.load_state_dict(saved["model"])
        optimizer.load_state_dict(saved["optimizer"])
        step = saved["step"]
        print(f"Carrying on from step {step}")
    params = sum(p.numel() for p in model.parameters())
    print(f"Lantern has {params / 1e6:.1f} million parameters")

    def learning_rate(s):
        if s < 200:
            return 1e-3 * (s + 1) / 200
        progress = min(1.0, (s - 200) / max(1, total_steps - 200))
        return 1e-4 + 0.5 * (1e-3 - 1e-4) * (1 + math.cos(math.pi * progress))

    @torch.no_grad()
    def check_loss():
        model.eval()
        losses = []
        for _ in range(20):
            x, y = batch(check, batch_size, CONFIG["context"])
            with torch.autocast("cpu", dtype=torch.bfloat16):
                losses.append(F.cross_entropy(model(x).float().flatten(0, 1), y.flatten()).item())
        model.train()
        return sum(losses) / len(losses)

    def save():
        os.makedirs(WORK, exist_ok=True)
        torch.save({"model": model.state_dict(), "optimizer": optimizer.state_dict(), "step": step}, STATE)
        small = {k: v.to(torch.bfloat16) for k, v in model.state_dict().items()}
        torch.save({"config": CONFIG, "step": step, "weights": small}, WEIGHTS + ".tmp")
        os.replace(WEIGHTS + ".tmp", WEIGHTS)

    started = time.time()
    seen = 0
    while step < total_steps and time.time() - started < minutes * 60:
        for group in optimizer.param_groups:
            group["lr"] = learning_rate(step)
        source = family if random.random() < family_share else data
        x, y = batch(source, batch_size, CONFIG["context"])
        with torch.autocast("cpu", dtype=torch.bfloat16):
            loss = F.cross_entropy(model(x).float().flatten(0, 1), y.flatten())
        optimizer.zero_grad(set_to_none=True)
        loss.backward()
        nn.utils.clip_grad_norm_(model.parameters(), 1.0)
        optimizer.step()
        step += 1
        seen += x.numel()
        if step % 50 == 0:
            speed = seen / (time.time() - started)
            print(f"step {step:6d}  loss {loss.item():.3f}  {speed:,.0f} words/s", flush=True)
        if step % 500 == 0:
            print(f"step {step:6d}  check loss {check_loss():.3f}", flush=True)
            save()
    save()
    print(f"Saved at step {step}. Check loss {check_loss():.3f}")


# ---- Talking ----

def load_lantern():
    if not os.path.exists(WEIGHTS):
        sys.exit("Lantern hasn't been trained yet: run prepare, then train.")
    saved = torch.load(WEIGHTS)
    model = Lantern(**saved["config"])
    model.load_state_dict({k: v.float() for k, v in saved["weights"].items()})
    return model.eval()


@torch.no_grad()
def tell(start, length=300, temperature=0.8, top_k=40, seed=None):
    if seed is not None:
        torch.manual_seed(seed)
    model, tok = load_lantern(), load_tokenizer()
    end = tok.token_to_id(END)
    ids = torch.tensor([tok.encode(start).ids])
    for _ in range(length):
        logits = model(ids[:, -model.context:])[0, -1] / temperature
        cutoff = torch.topk(logits, top_k).values[-1]
        logits[logits < cutoff] = -float("inf")
        nxt = torch.multinomial(F.softmax(logits, dim=-1), 1)
        if nxt.item() == end:
            break
        ids = torch.cat([ids, nxt[None]], dim=1)
    return tok.decode(ids[0].tolist())


def main():
    parser = argparse.ArgumentParser(description="Lantern, a tiny language model")
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("prepare", help="download the stories and build the vocabulary")
    p.add_argument("--megabytes", type=int, default=200)
    t = sub.add_parser("train", help="train, or keep training")
    t.add_argument("--minutes", type=float, default=60)
    t.add_argument("--steps", type=int, default=12000, help="length of the whole training plan")
    t.add_argument("--batch", type=int, default=32)
    t.add_argument("--family", type=float, default=0.01, help="share of family stories")
    s = sub.add_parser("tell", help="let Lantern continue a story")
    s.add_argument("start", nargs="?", default="Once upon a time")
    s.add_argument("--length", type=int, default=300)
    s.add_argument("--temperature", type=float, default=0.8)
    s.add_argument("--seed", type=int)
    args = parser.parse_args()
    torch.set_num_threads(os.cpu_count() or 4)
    if args.command == "prepare":
        prepare(args.megabytes)
    elif args.command == "train":
        train(args.minutes, args.steps, args.batch, args.family)
    else:
        print(tell(args.start, args.length, args.temperature, seed=args.seed))


if __name__ == "__main__":
    main()
