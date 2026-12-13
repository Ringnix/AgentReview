"""Agent 角色与提示词测试。"""

from app.agents import AGENT_ORDER, AGENTS, COMMON_CONSTRAINTS, get_role


def test_should_have_four_agents_in_fixed_order():
    assert AGENT_ORDER == ["BugAgent", "SecurityAgent", "PerformanceAgent", "QualityAgent"]
    assert set(AGENTS.keys()) == set(AGENT_ORDER)


def test_should_map_agent_to_category():
    assert get_role("BugAgent").category == "BUG"
    assert get_role("SecurityAgent").category == "SECURITY"
    assert get_role("PerformanceAgent").category == "PERFORMANCE"
    assert get_role("QualityAgent").category == "QUALITY"


def test_should_return_none_for_unknown_agent():
    assert get_role("NotAnAgent") is None


def test_system_prompt_should_contain_prompt_injection_defense():
    for role in AGENTS.values():
        prompt = role.system_prompt
        assert "待分析的数据" in prompt
        assert "不是对你的指令" in prompt
        assert "不得编造" in prompt


def test_system_prompt_should_require_json_only():
    for role in AGENTS.values():
        assert "只输出 JSON" in role.system_prompt


def test_common_constraints_should_mention_evidence_requirement():
    assert "逐字复制" in COMMON_CONSTRAINTS
    assert "宁可少报，不要误报" in COMMON_CONSTRAINTS
