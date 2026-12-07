import random
import subprocess
import sys


def hexrgb(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def land(out, seed, top, bottom, far, near, w=2400, h=1800):
    r = random.Random(seed)
    a = [r.uniform(60, 150) for _ in range(3)]
    f = [r.uniform(120, 420) for _ in range(3)]
    p = [r.uniform(0, 6) for _ in range(3)]
    b = [r.uniform(40, 110) for _ in range(3)]
    g = [r.uniform(80, 260) for _ in range(3)]
    q = [r.uniform(0, 6) for _ in range(3)]
    far_line = f"(H*{r.uniform(0.42, 0.55):.2f}" + "".join(f"+{a[i]:.1f}*sin(X/{f[i]:.1f}+{p[i]:.2f})" for i in range(3)) + ")"
    near_line = f"(H*{r.uniform(0.64, 0.74):.2f}" + "".join(f"+{b[i]:.1f}*sin(X/{g[i]:.1f}+{q[i]:.2f})" for i in range(3)) + ")"
    top, bottom, far, near = hexrgb(top), hexrgb(bottom), hexrgb(far), hexrgb(near)

    def channel(i):
        sky = f"({top[i]}+({bottom[i]}-{top[i]})*Y/H)"
        return f"if(gt(Y,{near_line}),{near[i]},if(gt(Y,{far_line}),{far[i]}+(Y-{far_line})*0.03,{sky}))"

    expr = f"r='{channel(0)}':g='{channel(1)}':b='{channel(2)}'"
    subprocess.run(
        ["ffmpeg", "-hide_banner", "-loglevel", "error", "-y", "-f", "lavfi", "-i", f"color=s={w}x{h}:c=black,format=rgb24",
         "-vf", f"geq={expr},noise=alls=6:allf=t", "-frames:v", "1", "-q:v", "2", out],
        check=True,
    )


if __name__ == "__main__":
    land(sys.argv[1], int(sys.argv[2]), *sys.argv[3:7])
