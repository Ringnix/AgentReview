"""Regenerate the report charts and diagrams from the archived inputs."""

import argparse
from collections import Counter
import csv
import json
from pathlib import Path
from statistics import median

import matplotlib as mpl
mpl.use("Agg")
import matplotlib.pyplot as plt
from matplotlib import font_manager
from matplotlib.patches import FancyBboxPatch

EVIDENCE = Path(__file__).resolve().parent


def figure(name, fig, output):
    for ext in ("svg", "pdf", "png"):
        fig.savefig(output / f"{name}.{ext}", dpi=600, facecolor="white")
    plt.close(fig)


def sequence(name, steps, output):
    fig, ax = plt.subplots(figsize=(6, 1.35), layout="constrained")
    ax.axis("off")
    n = len(steps)
    ax.set(xlim=(0, n), ylim=(0, 1))
    for i, label in enumerate(steps):
        ax.add_patch(FancyBboxPatch((i+.06,.28),.76,.45,boxstyle="round,pad=.02",
                                    ec="#35556A",fc="#F0F5F7",lw=.8))
        ax.text(i+.44,.505,label,ha="center",va="center",fontsize=8.5)
        if i+1 < n:
            ax.annotate("",xy=(i+1.04,.505),xytext=(i+.84,.505),
                        arrowprops={"arrowstyle":"->","color":"#35556A","lw":.85})
    figure(name, fig, output)


def make_figures(rows, historical, output, font):
    font_manager.fontManager.addfont(font)
    family = font_manager.FontProperties(fname=font).get_name()
    mpl.rcParams.update({"font.family":[family,"DejaVu Sans"],"font.size":9,
                         "svg.fonttype":"none","pdf.fonttype":42,"axes.spines.top":False,
                         "axes.spines.right":False,"axes.unicode_minus":False})
    steps = {
        "专项-计划": ["需求调研","用例与\n验收准则","接口和\n实体关系","原型验证","交付核对"],
        "专项-流程": ["登录","创建项目","提交源码","启动评审","复查与反馈"],
        "专项-状态": ["待执行","预处理","评审","汇总","完成"],
        "专项-架构": ["Vue 工作台","Java 接口\n及任务","RULE / AI","证据融合","MySQL 与\n报告导出"],
        "综合-主线": ["提交与校验","建立任务","规则扫描或\n模型调度","融合与入库","报告与反馈"],
        "综合-证据": ["候选问题","格式及\n源码核验","归一化与\n同类去重","合并来源","定位与\n复查"],
        "综合-恢复": ["任务提交","记录执行\n状态","识别失败\n阶段","重试对应\n执行范围","汇总并\n核对覆盖"],
    }
    for name, labels in steps.items():
        sequence(name, labels, output)
    fig, ax=plt.subplots(figsize=(6,2.4),layout="constrained")
    for j, name in enumerate(("Java","Python","Vite")):
        group=[r for r in rows if r["suite"]==name]
        ax.scatter([r["seconds"] for r in group],[j-.17,j,j+.17],color="#235B76",s=24)
        ax.scatter([median(r["seconds"] for r in group)],[j],marker="|",color="#202020",s=190)
    ax.set(xlabel="耗时（秒）",yticks=[0,1,2],yticklabels=["Java","Python","Vite"],ylim=(-.5,2.5),xlim=(0,None))
    ax.grid(axis="x",alpha=.22)
    figure("综合-复测", fig, output)

    fig, ax=plt.subplots(figsize=(6,2.6),layout="constrained")
    modes=("RULE","SINGLE","MULTI")
    colors=("#526875","#346F91","#9C4A2F")
    for j,(m,c) in enumerate(zip(modes,colors)):
        counts=[len(x[m]["issues"]) for x in historical["samples"].values()]
        ax.barh([0+(j-1)*.23,1+(j-1)*.23],counts,.19,color=c,
                label=("规则","单 Agent","多 Agent")[j])
    ax.set(xlabel="报告条目数（条）",yticks=[0,1],yticklabels=["预设缺陷片段","参照片段"],ylim=(-.5,1.58))
    ax.legend(ncols=3,loc="upper center",frameon=False)
    figure("综合-实验", fig, output)

    with (EVIDENCE/"main-复测用例.csv").open(encoding="utf-8-sig",newline="") as stream:
        cases=Counter((r["suite"], r["group"].split(".")[2] if r["suite"]=="Java" else
                       r["group"].rsplit(".",1)[-1].removeprefix("test_"),r["outcome"])
                      for r in csv.DictReader(stream) if r["run"]=="1")
    groups=sorted({(suite,group) for suite,group,_ in cases},
                  key=lambda x:(x[0],-sum(cases[x+(state,)] for state in ("passed","skipped","failure","error")),x[1]))
    fig,ax=plt.subplots(figsize=(6,4.4),layout="constrained")
    passed=[cases[g+("passed",)] for g in groups]
    skipped=[cases[g+("skipped",)] for g in groups]
    other=[cases[g+("failure",)]+cases[g+("error",)] for g in groups]
    pos=list(range(len(groups)))
    ax.barh(pos,passed,color="#275a71",height=.62,label="通过")
    ax.barh(pos,skipped,left=passed,color="#cccccc",height=.62,label="跳过")
    if any(other):
        ax.barh(pos,other,left=[a+b for a,b in zip(passed,skipped)],color="#a24230",height=.62,label="失败")
    ax.set(yticks=pos,yticklabels=[f"{s} · {g}" for s,g in groups],xlabel="不同用例数（项）")
    ax.invert_yaxis()
    ax.grid(axis="x",alpha=.2)
    ax.legend(frameon=False,loc="lower left",bbox_to_anchor=(0,1.005),ncols=3)
    figure("用例分布", fig, output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="Directory for the generated figures")
    parser.add_argument("--font", type=Path, default=Path("C:/Windows/Fonts/simsun.ttc"),
                        help="Path to a font that supports Chinese")
    args = parser.parse_args()
    with (EVIDENCE / "main-复测逐轮.csv").open(encoding="utf-8-sig", newline="") as stream:
        rows = list(csv.DictReader(stream))
    for row in rows:
        row["seconds"] = float(row["seconds"])
    historical = json.loads((EVIDENCE / "历史对照-2026-12-13.json").read_text(encoding="utf-8-sig"))
    args.output.mkdir(parents=True, exist_ok=True)
    make_figures(rows, historical, args.output, args.font)


if __name__ == "__main__":
    main()
