"""从截图里扫二维码，给 check.ps1 用。扫不出来时把那一块画成字，看日志就知道屏幕上是什么。

用法：python scan.py 截图.png 二维码左边 上边 边长
码的右边隔 24 有一行黑字。连那行字都没有，说明截图里根本没有这个窗口，只打印“看不见”。
"""
import sys

import cv2
import numpy

path, x, y, side = sys.argv[1], *map(int, sys.argv[2:5])
image = cv2.imdecode(numpy.fromfile(path, numpy.uint8), cv2.IMREAD_COLOR)
part = image[y : y + side, x : x + side]
for scale in (1, 2, 3):
    big = cv2.resize(part, None, fx=scale, fy=scale, interpolation=cv2.INTER_NEAREST)
    for detector in (cv2.QRCodeDetectorAruco(), cv2.QRCodeDetector()):
        text = detector.detectAndDecode(big)[0]
        if text:
            print(text)
            sys.exit()
words = cv2.cvtColor(image[y : y + 19, x + side + 24 : x + side + 184], cv2.COLOR_BGR2GRAY)
if words.min() > 100:
    print("看不见")
    sys.exit()
grey = cv2.cvtColor(part, cv2.COLOR_BGR2GRAY)
print(f"没扫出来：{image.shape[1]}x{image.shape[0]} 的图，从 {x},{y} 起 {side} 见方，最暗 {grey.min()}，最亮 {grey.max()}")
for row in grey[::4, ::4]:
    print("".join("#" if value < 128 else "+" if value < 200 else "-" if value < 250 else "." for value in row))
