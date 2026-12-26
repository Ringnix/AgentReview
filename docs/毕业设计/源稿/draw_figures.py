"""Export figure masters and print-resolution Word images."""

import csv
from pathlib import Path
from statistics import median

import matplotlib as mpl
import matplotlib.pyplot as plt
from matplotlib import font_manager
from matplotlib.patches import FancyArrowPatch, FancyBboxPatch

ROOT = Path(__file__).resolve().parent
OUTPUT = ROOT / "图件"
REPOSITORY = ROOT.parents[2]
if not (REPOSITORY / "ai-service").is_dir():
    REPOSITORY /= "AgentReview"
RESULT = REPOSITORY / "docs/毕业设计/对照实验/排序证据结果/summary.csv"
font_manager.fontManager.addfont(r"C:\Windows\Fonts\msyh.ttc")
mpl.rcParams.update({"font.family": "sans-serif",
                     "font.sans-serif": ["Microsoft YaHei", "Arial", "DejaVu Sans"], "font.size": 9,
                     "pdf.fonttype": 42, "svg.fonttype": "none", "axes.spines.top": False,
                     "axes.spines.right": False, "axes.unicode_minus": False})


def save(fig, name):
    fig.savefig(OUTPUT / f"{name}.pdf", facecolor="white")
    fig.savefig(OUTPUT / f"{name}.svg", facecolor="white")
    fig.savefig(OUTPUT / f"{name}.png", dpi=600, facecolor="white")
    plt.close(fig)


def architecture():
    fig = plt.figure(figsize=(6.02, 2.57))
    ax = fig.add_axes((0, 0, 1, 1), xlim=(0, 100), ylim=(0, 44))
    ax.axis("off")
    nodes = ((4, 26, 21, "Vue 界面"), (36, 26, 25, "Spring Boot 后端"),
             (73, 26, 23, "Python 分析服务"), (36, 7, 25, "MySQL 数据库"),
             (73, 7, 23, "本地 Git 仓库"))
    for x, y, width, label in nodes:
        ax.add_patch(FancyBboxPatch((x, y), width, 10, boxstyle="round,pad=0.1,rounding_size=1.4",
                                   ec="#233c50", fc="#f2f6f8", lw=0.8))
        ax.text(x + width/2, y + 5, label, ha="center", va="center", color="#162635")
    for start, end, label, x, y in (
        ((25.4, 31), (35.7, 31), "REST", 30.5, 32.5),
        ((61.3, 31), (72.7, 31), "内部 API", 67, 32.5),
        ((48.5, 25.7), (48.5, 17.3), "状态与报告", 48, 21.3),
        ((84.5, 25.7), (84.5, 17.3), "版本与源码", 84, 21.3),
    ):
        ax.add_patch(FancyArrowPatch(start, end, arrowstyle="-|>", mutation_scale=9,
                                    lw=0.8, color="#435563"))
        ax.text(x, y, label, ha="right" if start[0] == end[0] else "center",
                va="center" if start[0] == end[0] else "bottom", color="#435563", fontsize=7.3)
    save(fig, "3-1")


def results():
    with RESULT.open(encoding="utf-8", newline="") as stream:
        rows = {(r["strategy"], r["kind"]): float(r["f1"])*100 for r in csv.DictReader(stream)
                if r["scope"] == "overall"}
    fig, ax = plt.subplots(figsize=(6.02, 2.75), layout="constrained")
    for i, (key, label, color, marker) in enumerate((
        ("diff", "仅差异", "#68757e", "o"), ("directory", "同目录上下文", "#9da7ad", "s"),
        ("dependency", "排序依赖证据", "#12647a", "D"),
    )):
        values = [rows[key, kind] for kind in ("files", "tests")]
        ax.scatter(values, [1 + (i-1)*.16, (i-1)*.16], label=label, c=color, marker=marker, s=30, zorder=3)
    ax.set_yticks([1, 0], ["影响文件", "推荐测试"])
    ax.set(ylim=(-.48, 1.48), xlim=(0, max(40, 5 + max(rows.values()))), xlabel="微平均 F1（%）")
    ax.grid(axis="x", color="#e2e6e8", linewidth=.7)
    ax.tick_params(axis="y", length=0)
    ax.legend(loc="upper center", bbox_to_anchor=(.5, 1.2), ncol=3, frameon=False)
    save(fig, "6-1")


def workflow(name, labels):
    fig, ax = plt.subplots(figsize=(6.02, 1.25), layout="constrained")
    ax.set(xlim=(0,len(labels)),ylim=(0,1))
    ax.axis("off")
    for i,label in enumerate(labels):
        ax.add_patch(FancyBboxPatch((i+.05,.22),.81,.57,boxstyle="round,pad=.015",
                                    ec="#35566b",fc="#edf4f7",lw=.8))
        ax.text(i+.455,.505,label,ha="center",va="center",fontsize=9)
        if i:
            ax.annotate("",xy=(i+.03,.505),xytext=(i-.13,.505),
                        arrowprops={"arrowstyle":"->","color":"#35566b","lw":.9})
    save(fig,name)


def data_objects():
    fig, ax = plt.subplots(figsize=(6.02,2.3),layout="constrained")
    ax.set(xlim=(0,100),ylim=(0,45))
    ax.axis("off")
    boxes = [(1,24,24,15,"账号身份\nowner_id"),(32,23,33,17,"变更风险报告\nid · 两侧提交 · 状态"),
             (74,24,25,15,"Git 仓库\n提交对象与路径"),(33,1,31,13,"报告 JSON\n发现、证据与行快照")]
    for x,y,w,h,label in boxes:
        ax.add_patch(FancyBboxPatch((x,y),w,h,boxstyle="round,pad=.25",ec="#35566b",fc="#edf4f7",lw=.8))
        ax.text(x+w/2,y+h/2,label,ha="center",va="center")
    for start,end in [((26,33),(31,33)),((73,33),(66,33)),((48,22),(48,15))]:
        ax.annotate("",xy=end,xytext=start,arrowprops={"arrowstyle":"->","color":"#35566b","lw":1})
    ax.text(46.5,18.5,"存入 report_json",ha="right",va="center",fontsize=8)
    ax.text(13,20,"逻辑归属",ha="center",va="top",fontsize=8)
    ax.text(86.5,20,"版本来源",ha="center",va="top",fontsize=8)
    save(fig,"3-2")


def offline_figures():
    def read(name):
        with (ROOT/"数据"/name).open(encoding="utf-8-sig",newline="") as f:
            return list(csv.DictReader(f))
    rows=read("逐提交.csv")
    trials=read("离线三轮耗时.csv")
    languages=("java","python","typescript")
    titles=("Java","Python","TypeScript")
    colors=("#13647b","#596c78","#9a4b31")

    fig,ax=plt.subplots(figsize=(6.02,2.5),layout="constrained")
    for j,(lang,title,color) in enumerate(zip(languages,titles,colors)):
        subset=[r for r in rows if r["language"]==lang]
        ax.scatter([int(r["seed_lines"]) for r in subset],
                   [j+(i-(len(subset)-1)/2)*.025 for i in range(len(subset))],
                   color=color,s=24,alpha=.85)
        ax.text(1.02,j,f"n={len(subset)}",transform=ax.get_yaxis_transform(),va="center",fontsize=8)
    ax.set(xlabel="种子文件差异行数（新增与删除合计，对数坐标）",xscale="log",
           yticks=range(3),yticklabels=titles,ylim=(-.5,2.5))
    ax.grid(axis="x",alpha=.2)
    save(fig,"1-1")

    fig,ax=plt.subplots(figsize=(6.02,3.1),layout="constrained")
    keys=[("expanded","扩展集"),("holdout","留出集"),("confirm","后续验证集")]
    labels=[]
    for i,(cohort,label) in enumerate(keys):
        for j,(key,kind) in enumerate((("files","文件"),("tests","测试"))):
            y=2*i+j
            subset=[r for r in rows if r["cohort"]==cohort]
            total=sum(int(r[key+"_ref"]) for r in subset)
            reverse=sum(int(r[key+"_reverse"]) for r in subset)
            ranked=sum(int(r[key+"_ranked"]) for r in subset)
            labels.append(f"{label} · {kind}（{total} 项）")
            ax.barh(y-.17,100*reverse/total,.28,color="#637783",label="两跳反向导入" if y==0 else None)
            ax.barh(y+.17,100*ranked/total,.28,color="#12647a",label="排序前 16 个" if y==0 else None)
            for val,yy in ((reverse,y-.17),(ranked,y+.17)):
                ax.text(100*val/total+1,yy,str(val),va="center",fontsize=8)
    ax.set(xlabel="候选覆盖率（%）",yticks=range(6),yticklabels=labels,xlim=(0,107),ylim=(5.6,-.65))
    ax.grid(axis="x",alpha=.18)
    ax.legend(frameon=False,loc="lower left",bbox_to_anchor=(0,1.01),ncols=2)
    save(fig,"4-1")

    fig,ax=plt.subplots(figsize=(6.02,2.95),layout="constrained")
    for j,(lang,title,color) in enumerate(zip(languages,titles,colors)):
        subset=[r for r in rows if r["language"]==lang]
        for index,row in enumerate(subset):
            rounds=[item for item in trials if item["case"]==row["case"]]
            y=j+(index-(len(subset)-1)/2)*.022
            x1=median(float(r["reverse_ms"]) for r in rounds)
            x2=median(float(r["ranked_ms"]) for r in rounds)
            ax.plot([x1,x2],[y,y],color=color,alpha=.30,lw=.7)
            ax.scatter([x1],[y],facecolors="white",edgecolors=color,s=22,linewidths=.8)
            ax.scatter([x2],[y],marker="D",c=color,s=14)
    ax.set(xlabel="本地索引及候选选择耗时（毫秒，对数坐标）",xscale="log",
           yticks=range(3),yticklabels=titles,ylim=(-.5,2.5))
    ax.grid(axis="x",alpha=.2)
    ax.text(.01,1.02,"空心圆 两跳反向导入    实心菱形 排序证据",transform=ax.transAxes,fontsize=9)
    save(fig,"6-2")


if __name__ == "__main__":
    OUTPUT.mkdir(exist_ok=True)
    architecture()
    if RESULT.exists():
        results()
    data_objects()
    workflow("3-3",("导入仓库\n选定提交","计算差异\n按需展开行","提交风险报告\n轮询完成","历史读取\n比较或导出"))
    workflow("5-1",("锁定版本\n选取源码","分配证据编号\n生成候选","校验引证\n按维度汇总","更新报告\n存储原文"))
    offline_figures()
