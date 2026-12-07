# 图标提示词模板（喂给生图 AI 的文本）

改这个文件就能重出图标，不需要动代码。

**用法三步**

1. 复制下面「提示词正文」里的整段英文，粘给生图工具，参考图用 `ai-companion/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png`，风格贴合度选 high。
2. 出图存成 `design/icon/source.png`。
3. 跑 `python design/icon/make_icons.py design/icon/source.png`，五档密度的 `mipmap-*/ic_launcher_foreground.png` 会覆盖过去。

生图参数：`1024x1024`、`quality=high`、`image1=` 上面那张参考图、`input_fidelity=high`。

---

## 提示词正文（复制这一段）

```text
App icon artwork, same art style as the reference mascot: cute chibi white rabbit, thick uniform dark navy outline, flat vector sticker style, cream-white fur, pink inner ears, big eyes, tiny pink nose, blush cheeks.

Scene: rabbit slacking off at work — leaning back in a light-blue office chair, feet up on a small white office desk, one paw holding a smartphone, content sleepy closed-eye smile.

On the desk: a small monitor whose screen shows one cute fish icon, and a coffee mug.

CRITICAL COMPOSITION: the whole scene is a compact self-contained sticker, fully inside the canvas, nothing touching or crossing any edge, at least 12% empty margin on all four sides, subject drawn small and seen from the front so it ends well above the bottom edge, perfectly centered. Solid flat #EAF5FC background covering the whole canvas, completely uniform, no checkerboard, no pattern, no shadow, no gradient. Only light blue, cream white, pink and dark navy colors, no text, no letters, no watermark.
```

---

## 可改的四处

| 段落 | 当前内容 | 什么时候改 |
| --- | --- | --- |
| 第 1 段：风格锚点 | 白兔、粗深藏青描边、扁平贴纸、粉耳、腮红 | 换吉祥物或换画风才动。和 `ai-companion` 的图标是同一套语言，改了就和隔壁 App 不像了 |
| 第 2 段：场景 | 瘫在办公椅上、脚搭桌子、爪子捏手机、眯眼笑 | 日常主要改这里。写「谁 + 什么姿态 + 什么表情」，一句说完 |
| 第 3 段：道具 | 显示器里一条鱼、一杯咖啡 | 道具控制在 3 个以内。多了缩到 48px 会糊成一团 |
| 第 4 段：构图与底色 | 留白 12%、居中、纯色底、颜色白名单 | **不要删**。删了就会裁耳朵，原因见下 |

改道具时把第 3 段整句替换，例如：

```text
On the desk: a stack of resumes, a desk lamp, and a takeaway coffee cup.
```

改姿态时把第 2 段的破折号后面换掉，例如：

```text
Scene: rabbit preparing for a job interview — sitting upright in a light-blue office chair, both paws holding a paper resume, confident smile with a sparkle in the eye.
```

---

## 第 4 段为什么不能动

自适应图标的可见圆只有画布 108dp 里的 72dp，安全区更小（66dp）。图上的内容如果贴边，装到桌面就会被圆形蒙版切掉——第一版就是这么把兔耳朵切了的。

所以第 4 段要求「整幅场景自带留边 + 元素不触边」。生成后 `make_icons.py` 再按 `CONTENT_RATIO = 0.64` 缩一次，这个数值是按可见圆反算的，改小会更保险但图标显小，改大会切边。

另外两条经验：

- **底色写纯色，不要写 transparent。** 模型会把「透明」画成灰色棋盘格，那个棋盘格是画在图上的假透明，后期抠图会把桌面掏空。
- **显式写 no text / no watermark。** 生图工具默认会在右下角压一行「AI生成」水印，抠图时会留残影；写了这句就干净了。

---

## 出图后自检

- 兔耳朵、椅背、桌沿、杯子在圆内是否完整（缺一个就说明留白不够，回到第 4 段把 12% 提到 15%）
- 缩到 48px 还能不能看出「兔子在工位」——看不出就把道具减到 2 个
- 桌面图标效果对比图：`design/icon/preview/icon_vs_reference.png`
