"""v2 资产负债表接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import BalanceSheetParams, TuShareClientError
from app.schemas.v2.stock import BalanceSheetItem
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-balance-sheet"


def _balance_sheet_df() -> pd.DataFrame:
    # 一行 = 一只股票一个报告期的一种报表类型
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "ann_date": "20261024",
                "f_ann_date": "20261024",
                "end_date": "20260930",
                "report_type": "1",
                "comp_type": "1",
                "end_type": "3",
                "total_share": 125619.78,
                "money_cap": 1.5e11,
                "accounts_receiv": 1.2e9,
                "inventories": 4.2e10,
                "total_cur_assets": 2.5e11,
                "fix_assets": 2.1e10,
                "total_nca": 8.0e10,
                "total_assets": 3.3e11,
                "st_borr": None,
                "total_cur_liab": 6.0e10,
                "total_ncl": 1.0e10,
                "total_liab": 7.0e10,
                "minority_int": 1.0e9,
                "total_hldr_eqy_exc_min_int": 2.6e11,
                "total_hldr_eqy_inc_min_int": 2.6e11,
                "total_liab_hldr_eqy": 3.3e11,
                "update_flag": "1",
            },
            {
                "ts_code": "600519.SH",
                "ann_date": "20261024",
                "f_ann_date": "20261024",
                "end_date": "20260331",
                "report_type": "2",
                "comp_type": "1",
                "end_type": "1",
                "money_cap": 1.4e11,
                "total_assets": 3.1e11,
                "total_liab": 6.5e10,
                "total_liab_hldr_eqy": 3.1e11,
                "update_flag": "1",
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _balance_sheet_df() if df is None else df
        self._error = error
        self.last_params: BalanceSheetParams | None = None

    def fetch_balance_sheet(self, params: BalanceSheetParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_params = params
        return self._df


class BalanceSheetApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_按ts_code返回资产负债表(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取资产负债表成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["end_date"], "20260930")
        self.assertEqual(first["report_type"], "1")
        self.assertEqual(first["total_assets"], 3.3e11)
        self.assertEqual(first["total_liab_hldr_eqy"], 3.3e11)
        # 空值不输出 null
        self.assertNotIn("st_borr", first)
        self.assertNotIn("use_right_assets", first)

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertIsNone(fake.last_params.period)
        self.assertIsNone(fake.last_params.report_type)
        self.assertIsNone(fake.last_params.start_date)
        self.assertIsNone(fake.last_params.end_date)

    def test_period_report_type与公告日区间透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "period": "20250930",
                "report_type": "2",
                "start_date": "20260101",
                "end_date": "20261231",
            },
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.period, "20250930")
        self.assertEqual(fake.last_params.report_type, "2")
        self.assertEqual(fake.last_params.start_date, "20260101")
        self.assertEqual(fake.last_params.end_date, "20261231")

    def test_公告日区间颠倒返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "start_date": "20261231",
                "end_date": "20260101",
            },
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("start_date 不能晚于 end_date", response.json()["detail"])
        self.assertIsNone(fake.last_params)

    def test_缺少ts_code返回422(self) -> None:
        # ts_code 是必填 Query 参数，缺省由 FastAPI 直接拦掉，不会打上游
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 422)
        self.assertIsNone(fake.last_params)

    def test_ts_code为空白返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "   "})

        self.assertEqual(response.status_code, 400)
        self.assertIn("ts_code 不能为空", response.json()["detail"])
        self.assertIsNone(fake.last_params)

    def test_report_type只允许1和2(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH, params={"ts_code": "600519.SH", "report_type": "3"}
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("report_type 只支持 1", response.json()["detail"])
        # 参数不合法时不应该真的打上游
        self.assertIsNone(fake.last_params)

    def test_空表返回空列表而非报错(self) -> None:
        self._override(_FakeTuShareClient(df=pd.DataFrame()))

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_触及单次上限时标记truncated(self) -> None:
        self._override(
            _FakeTuShareClient(
                df=pd.DataFrame({"ts_code": ["600519.SH"] * 10000})
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 10000)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询资产负债表失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])

    def test_schema字段与tushare文档一致(self) -> None:
        # tushare balancesheet_vip 文档列出的全部 158 个返回字段
        expected_fields = {
            "ts_code", "ann_date", "f_ann_date", "end_date", "report_type",
            "comp_type", "end_type", "total_share", "cap_rese", "undistr_porfit",
            "surplus_rese", "special_rese", "money_cap", "trad_asset",
            "notes_receiv", "accounts_receiv", "oth_receiv", "prepayment",
            "div_receiv", "int_receiv", "inventories", "amor_exp",
            "nca_within_1y", "sett_rsrv", "loanto_oth_bank_fi", "premium_receiv",
            "reinsur_receiv", "reinsur_res_receiv", "pur_resale_fa",
            "oth_cur_assets", "total_cur_assets", "fa_avail_for_sale",
            "htm_invest", "lt_eqt_invest", "invest_real_estate", "time_deposits",
            "oth_assets", "lt_rec", "fix_assets", "cip", "const_materials",
            "fixed_assets_disp", "produc_bio_assets", "oil_and_gas_assets",
            "intan_assets", "r_and_d", "goodwill", "lt_amor_exp",
            "defer_tax_assets", "decr_in_disbur", "oth_nca", "total_nca",
            "cash_reser_cb", "depos_in_oth_bfi", "prec_metals", "deriv_assets",
            "rr_reins_une_prem", "rr_reins_outstd_cla", "rr_reins_lins_liab",
            "rr_reins_lthins_liab", "refund_depos", "ph_pledge_loans",
            "refund_cap_depos", "indep_acct_assets", "client_depos", "client_prov",
            "transac_seat_fee", "invest_as_receiv", "total_assets", "lt_borr",
            "st_borr", "cb_borr", "depos_ib_deposits", "loan_oth_bank",
            "trading_fl", "notes_payable", "acct_payable", "adv_receipts",
            "sold_for_repur_fa", "comm_payable", "payroll_payable", "taxes_payable",
            "int_payable", "div_payable", "oth_payable", "acc_exp",
            "deferred_inc", "st_bonds_payable", "payable_to_reinsurer",
            "rsrv_insur_cont", "acting_trading_sec", "acting_uw_sec",
            "non_cur_liab_due_1y", "oth_cur_liab", "total_cur_liab", "bond_payable",
            "lt_payable", "specific_payables", "estimated_liab", "defer_tax_liab",
            "defer_inc_non_cur_liab", "oth_ncl", "total_ncl", "depos_oth_bfi",
            "deriv_liab", "depos", "agency_bus_liab", "oth_liab",
            "prem_receiv_adva", "depos_received", "ph_invest", "reser_une_prem",
            "reser_outstd_claims", "reser_lins_liab", "reser_lthins_liab",
            "indept_acc_liab", "pledge_borr", "indem_payable", "policy_div_payable",
            "total_liab", "treasury_share", "ordin_risk_reser", "forex_differ",
            "invest_loss_unconf", "minority_int", "total_hldr_eqy_exc_min_int",
            "total_hldr_eqy_inc_min_int", "total_liab_hldr_eqy",
            "lt_payroll_payable", "oth_comp_income", "oth_eqt_tools",
            "oth_eqt_tools_p_shr", "lending_funds", "acc_receivable",
            "st_fin_payable", "payables", "hfs_assets", "hfs_sales",
            "cost_fin_assets", "fair_value_fin_assets", "cip_total",
            "oth_pay_total", "long_pay_total", "debt_invest", "oth_debt_invest",
            "oth_eq_invest", "oth_illiq_fin_assets", "oth_eq_ppbond",
            "receiv_financing", "use_right_assets", "lease_liab",
            "contract_assets", "contract_liab", "accounts_receiv_bill",
            "accounts_pay", "oth_rcv_total", "fix_assets_total", "update_flag",
        }
        self.assertEqual(set(BalanceSheetItem.model_fields.keys()), expected_fields)
        self.assertEqual(len(expected_fields), 158)


if __name__ == "__main__":
    unittest.main()
