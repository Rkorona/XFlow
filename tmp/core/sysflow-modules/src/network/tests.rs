//! Host tests for the network module.
//!
//! Everything runs against a fake root (`SYSFLOW_SYSFS_ROOT` in miniature) plus an injected command
//! runner, so no test starts a process and the parsers are exercised with the exact shapes a device
//! returns. The fixtures below are the reference device's tables, trimmed to the rows that matter.

use std::cell::RefCell;
use std::path::{Path, PathBuf};
use std::time::Duration;

use serde_json::{json, Value};

use sysflow_core::error::Error;
use sysflow_core::module::{Caps, Module};
use sysflow_core::sysfs::Sysfs;

use super::*;

// ---- fixtures ---------------------------------------------------------------------------------

const DEV: &str = "Inter-|   Receive                                                |  Transmit\n \
                   face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed\n    lo:     4000       8    0    0    0     0          0         0     4000       8    0    0    0     0       0          0\n wlan0:  1048576     100    0    0    0     0          0         0   209715      50    0    0    0     0       0          0\nrmnet_data0:  2048       2    0    0    0     0          0         0     1024       1    0    0    0     0       0          0\n";

const ROUTE: &str =
    "Iface\tDestination\tGateway \tFlags\tRefCnt\tUse\tMetric\tMask\t\tMTU\tWindow\tIRTT\n\
                     wlan0\t00000000\t0102A8C0\t0003\t0\t0\t600\t00000000\t0\t0\t0\n\
                     rmnet_data0\t00000000\t00000000\t0001\t0\t0\t700\t00000000\t0\t0\t0\n\
                     wlan0\t0002A8C0\t00000000\t0001\t0\t0\t600\t00FFFFFF\t0\t0\t0\n";

const TCP: &str = "  sl  local_address rem_address   st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode\n\
   0: 0402A8C0:C350 0101A8C0:01BB 01 00000000:00000000 02:00000064 00000000  10123        0 22222 2\n\
   1: 0402A8C0:C351 0101A8C0:01BB 06 00000000:00000000 02:00000064 00000000  10123        0 0 2\n\
   2: 0100007F:1F90 00000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 11111 1\n";

const TCP6: &str = "  sl  local_address                         remote_address                        st tx_queue rx_queue tr tm->when retrnsmt   uid  timeout inode\n\
   0: 00000000000000000000000001000000:1F90 00000000000000000000000000000000:0000 0A 00000000:00000000 00:00000000 00000000  1000        0 33333 1\n";

fn temp(name: &str) -> PathBuf {
    let dir = std::env::temp_dir().join(format!("sysflow-network-{}-{name}", std::process::id()));
    let _ = std::fs::remove_dir_all(&dir);
    std::fs::create_dir_all(&dir).unwrap();
    dir
}

fn write(root: &Path, rel: &str, text: &str) {
    let path = root.join(rel);
    std::fs::create_dir_all(path.parent().unwrap()).unwrap();
    std::fs::write(path, text).unwrap();
}

/// A fake device: three interfaces, both routing tables, both socket tables and the helper binaries.
fn fixture(name: &str) -> (PathBuf, NetworkModule) {
    let root = temp(name);
    write(&root, "proc/net/dev", DEV);
    write(&root, "proc/net/route", ROUTE);
    write(&root, "proc/net/tcp", TCP);
    write(&root, "proc/net/tcp6", TCP6);
    write(&root, "proc/net/if_inet6", "");
    write(
        &root,
        "proc/net/wireless",
        "Inter-| sta-|   Quality        |   Discarded packets               | Missed | WE\n \
         face | tus | link level noise |  nwid  crypt   frag  retry   misc | beacon | 22\n \
         wlan0: 0000   56.  -54.  -89.       0      0      0      0      0        0\n",
    );
    write(&root, "sys/class/net/wlan0/operstate", "up\n");
    write(&root, "sys/class/net/wlan0/carrier", "1\n");
    write(&root, "sys/class/net/wlan0/mtu", "1500\n");
    write(&root, "sys/class/net/wlan0/address", "aa:bb:cc:dd:ee:ff\n");
    write(&root, "sys/class/net/wlan0/speed", "866\n");
    write(&root, "sys/class/net/rmnet_data0/operstate", "up\n");
    write(&root, "sys/class/net/rmnet_data0/carrier", "0\n");
    write(&root, "sys/class/net/rmnet_data0/mtu", "1500\n");
    write(&root, "sys/class/net/rmnet_data0/address", "");
    write(&root, "sys/class/net/rmnet_data0/speed", "-1\n");
    write(&root, "sys/class/net/lo/operstate", "unknown\n");
    write(&root, "sys/class/net/lo/carrier", "1\n");
    write(&root, "sys/class/net/lo/mtu", "65536\n");
    write(&root, "sys/class/net/lo/address", "00:00:00:00:00:00\n");
    write(&root, "system/bin/ip", "");
    write(&root, "system/bin/settings", "");
    write(&root, "system/bin/cmd", "");
    write(&root, "system/bin/dumpsys", "");
    write(&root, "system/bin/iptables", "");
    write(&root, "system/bin/ip6tables", "");
    let module = NetworkModule::with_state_dir(Sysfs::new(&root), root.join("state"));
    (root, module)
}

/// `ip -o addr show`, as a device that is on Wi-Fi prints it.
const IP_ADDR: &str = "1: lo    inet 127.0.0.1/8 scope host lo\\       valid_lft forever preferred_lft forever\n\
2: wlan0    inet 192.168.1.23/24 brd 192.168.1.255 scope global wlan0\\       valid_lft forever preferred_lft forever\n\
3: wlan0    inet6 fe80::1234:5678/64 scope link \\       valid_lft forever preferred_lft forever\n\
4: rmnet_data0    inet 10.12.34.56/30 scope global rmnet_data0\\       valid_lft forever preferred_lft forever\n";

/// Records every argv it is asked to run, so a test can assert what was forked.
struct Runner {
    calls: RefCell<Vec<Vec<String>>>,
    ip: std::result::Result<String, String>,
}

impl Runner {
    fn new(ip: std::result::Result<String, String>) -> Self {
        Runner {
            calls: RefCell::new(Vec::new()),
            ip,
        }
    }

    fn run(
        &self,
        exe: &str,
        args: &[&str],
        _timeout: Duration,
    ) -> std::result::Result<String, Error> {
        let mut call = vec![exe.to_string()];
        call.extend(args.iter().map(|arg| arg.to_string()));
        self.calls.borrow_mut().push(call.clone());
        match args {
            ["-o", "addr", "show"] | ["ip", "-o", "addr", "show"] => match &self.ip {
                Ok(text) => Ok(text.clone()),
                Err(error) => Err(Error::io(error.clone())),
            },
            // Enough of `iptables -V` / `-S` / owner help for the probe tests.
            ["-V"] => Ok("iptables v1.8.7 (legacy)\n".to_string()),
            ["-m", "owner", "--help"] => Ok("owner match options:\n\
                                             [!] --uid-owner userid\n"
                .to_string()),
            ["-S"] => Ok("-P INPUT ACCEPT\n\
                          -P OUTPUT ACCEPT\n\
                          -N fw_OUTPUT\n\
                          -A OUTPUT -j fw_OUTPUT\n"
                .to_string()),
            ["-S", "OUTPUT"] => Ok("-P OUTPUT ACCEPT\n-A OUTPUT -j fw_OUTPUT\n".to_string()),
            _ => Err(Error::io(format!("unexpected: {args:?}"))),
        }
    }

    fn called(&self) -> usize {
        self.calls.borrow().len()
    }
}

// ---- probe and schema -------------------------------------------------------------------------

#[test]
fn probe_reports_the_three_sources_it_found() {
    let (_root, module) = fixture("probe-caps");
    let caps: Caps = module.probe();
    assert!(caps.supported, "reason: {:?}", caps.reason);
    for feature in ["interfaces", "counters", "link", "sockets"] {
        assert!(
            caps.features.iter().any(|item| item == feature),
            "missing {feature}: {:?}",
            caps.features
        );
    }
}

#[test]
fn an_empty_root_is_unsupported_rather_than_empty_values() {
    let root = temp("empty");
    let module = NetworkModule::new(Sysfs::new(&root));
    let caps = module.probe();
    assert!(!caps.supported);
    assert!(!module.schema().supported);
}

#[test]
fn schema_items_are_all_read_only_and_not_persisted() {
    let (_root, module) = fixture("schema");
    let schema = module.schema();
    assert!(schema.supported);
    let ids: Vec<&str> = schema.items.iter().map(|item| item.id.as_str()).collect();
    for id in [RX_KB, TX_KB, LINK, DEFAULT_IFACE, TCP_ESTABLISHED] {
        assert!(ids.contains(&id), "missing {id}");
    }
    for item in &schema.items {
        assert!(!item.persist, "{} must not be persisted", item.id);
        assert_eq!(item.ty, sysflow_core::schema::ItemType::Readonly);
    }
    assert_eq!(schema.items[0].unit.as_deref(), Some("kB"));
}

// ---- collect ----------------------------------------------------------------------------------

#[test]
fn collect_reports_totals_without_loopback_and_the_default_route() {
    let (_root, module) = fixture("collect");
    let value = module.collect(None).unwrap();
    // wlan0 + rmnet_data0, loopback excluded.
    assert_eq!(value[RX_KB], json!(1024 + 2));
    assert_eq!(value[TX_KB], json!(204 + 1));
    assert_eq!(value[LINK], json!("wifi"));
    assert_eq!(value[DEFAULT_IFACE], json!("wlan0"));
    // One ESTABLISHED row in tcp, none in tcp6 (its only row is LISTEN).
    assert_eq!(value[TCP_ESTABLISHED], json!(1));
}

#[test]
fn collect_honours_a_key_subset() {
    let (_root, module) = fixture("collect-keys");
    let keys = vec![LINK.to_string()];
    let value = module.collect(Some(&keys)).unwrap();
    assert_eq!(value, json!({ LINK: "wifi" }));
}

#[test]
fn a_missing_table_omits_its_item_instead_of_reporting_zero() {
    let root = temp("partial");
    // Only the counter table exists: link and sockets have no source.
    write(&root, "proc/net/dev", DEV);
    let module = NetworkModule::new(Sysfs::new(&root));
    let value = module.collect(None).unwrap();
    assert!(value.get(RX_KB).is_some());
    assert!(value.get(LINK).is_none());
    assert!(value.get(DEFAULT_IFACE).is_none());
    assert!(value.get(TCP_ESTABLISHED).is_none());
}

#[test]
fn no_default_route_is_reported_as_none() {
    let root = temp("airplane");
    write(
        &root,
        "proc/net/route",
        "Iface\tDestination\tGateway\tFlags\tRefCnt\tUse\tMetric\tMask\n",
    );
    let module = NetworkModule::new(Sysfs::new(&root));
    let value = module.collect(None).unwrap();
    assert_eq!(value[LINK], json!("none"));
    assert!(
        value.get(DEFAULT_IFACE).is_none(),
        "no route means no interface, not an empty string"
    );
}

#[test]
fn apply_is_refused_because_phase_one_is_read_only() {
    let (_root, module) = fixture("apply");
    let err = module.apply(&serde_json::Map::new()).unwrap_err();
    assert_eq!(err.code, sysflow_core::error::ErrorCode::Unsupported);
}

// ---- network interfaces -----------------------------------------------------------------------

#[test]
fn interfaces_payloads_classify_count_and_resolve_addresses() {
    let (_root, module) = fixture("interfaces");
    let runner = Runner::new(Ok(IP_ADDR.to_string()));
    let value = module.interfaces_with(&|exe, args, timeout| runner.run(exe, args, timeout));
    assert_eq!(value["link"], "wifi");
    assert_eq!(value["default_iface"], "wlan0");
    assert!(value["elapsed_ms"].as_u64().is_some());
    assert_eq!(runner.called(), 1, "exactly one fork for the address list");

    let ifaces = value["ifaces"].as_array().unwrap();
    let names: Vec<&str> = ifaces
        .iter()
        .map(|iface| iface["name"].as_str().unwrap())
        .collect();
    assert_eq!(names, vec!["lo", "rmnet_data0", "wlan0"]);

    let wlan = &ifaces[2];
    assert_eq!(wlan["kind"], "wifi");
    assert_eq!(wlan["up"], true);
    assert_eq!(wlan["carrier"], true);
    assert_eq!(wlan["mtu"], 1500);
    assert_eq!(wlan["speed_mbps"], 866);
    assert_eq!(wlan["rx_kb"], 1024);
    assert_eq!(
        wlan["addresses"],
        json!(["192.168.1.23/24", "fe80::1234:5678/64"])
    );

    let rmnet = &ifaces[1];
    assert_eq!(rmnet["kind"], "mobile");
    assert_eq!(rmnet["carrier"], false);
    assert!(
        rmnet.get("speed_mbps").is_none(),
        "a down link reports -1, which is not a speed"
    );
    // The interface has an empty `address` node, so no MAC is claimed.
    assert!(rmnet.get("mac").is_none());

    assert_eq!(ifaces[0]["kind"], "loopback");
}

#[test]
fn without_an_ip_binary_addresses_fall_back_to_ipv6_only() {
    let (root, _) = fixture("interfaces-fallback");
    std::fs::remove_file(root.join("system/bin/ip")).unwrap();
    write(
        &root,
        "proc/net/if_inet6",
        "00000000000000000000000001000000 01 80 10 80       lo\n\
         0000000000000000FFFF00000100007F 02 40 00 00  wlan0\n",
    );
    let module = NetworkModule::new(Sysfs::new(&root));
    let runner = Runner::new(Err("no ip".to_string()));
    let value = module.interfaces_with(&|exe, args, timeout| runner.run(exe, args, timeout));
    assert_eq!(runner.called(), 0, "no binary, no fork");
    let ifaces = value["ifaces"].as_array().unwrap();
    let wlan = ifaces
        .iter()
        .find(|iface| iface["name"] == "wlan0")
        .unwrap();
    assert_eq!(wlan["addresses"], json!(["::ffff:7f00:1/64"]));
}

#[test]
fn a_failing_ip_fork_falls_back_instead_of_failing_the_verb() {
    let (_root, module) = fixture("interfaces-ipfails");
    let runner = Runner::new(Err("ip exited with 1".to_string()));
    let value = module.interfaces_with(&|exe, args, timeout| runner.run(exe, args, timeout));
    assert_eq!(runner.called(), 1);
    let ifaces = value["ifaces"].as_array().unwrap();
    // /proc/net/if_inet6 is empty in the fixture, so no addresses are claimed at all.
    assert!(ifaces.iter().all(|iface| iface.get("addresses").is_none()));
}

#[test]
fn ip_output_is_parsed_per_interface() {
    let parsed = parse_ip_addr(IP_ADDR);
    assert_eq!(
        parsed.get("wlan0").unwrap(),
        &vec![
            "192.168.1.23/24".to_string(),
            "fe80::1234:5678/64".to_string()
        ]
    );
    assert_eq!(
        parsed.get("rmnet_data0").unwrap(),
        &vec!["10.12.34.56/30".to_string()]
    );
    // A paired veth reports `name@ifindex`; the index is not part of the name.
    let paired = parse_ip_addr("5: veth0@if3    inet 10.0.0.1/32 scope global veth0\n");
    assert_eq!(
        paired.get("veth0").unwrap(),
        &vec!["10.0.0.1/32".to_string()]
    );
}

// ---- probe ------------------------------------------------------------------------------------

#[test]
fn probe_fills_every_block_and_answers_the_firewall_questions() {
    let (_root, module) = fixture("probe");
    let runner = Runner::new(Ok(IP_ADDR.to_string()));
    let value = probe::run_with(&module.fs, &|exe, args, timeout| {
        runner.run(exe, args, timeout)
    });

    assert_eq!(value["counters"]["supported"], true);
    assert_eq!(value["counters"]["totals"]["rx_kb"], 1026);
    assert_eq!(value["route"]["link"]["kind"], "wifi");
    assert_eq!(value["route"]["link"]["iface"], "wlan0");
    assert_eq!(value["sockets"]["established"], 1);
    assert_eq!(value["sockets"]["by_state"]["LISTEN"], 2);
    assert_eq!(value["interfaces"]["supported"], true);
    assert_eq!(value["wireless"]["supported"], true);
    assert_eq!(value["ip"]["available"], true);

    let firewall = &value["firewall"];
    assert_eq!(firewall["available"], true);
    assert_eq!(firewall["ipv6"], true);
    assert_eq!(
        firewall["owner_match"], true,
        "the help output mentions uid-owner"
    );
    assert_eq!(
        firewall["blocks"]["iptables"]["filter"]["excerpt"][3],
        "-A OUTPUT -j fw_OUTPUT"
    );
    // The probe also reports the P2 sources even though they are not implemented yet.
    assert_eq!(value["dns"]["available"], true);
    assert_eq!(value["netpolicy"]["available"], true);
    assert_eq!(
        value["netstats"]["available"], false,
        "the stub has no netstats"
    );
    assert!(value["notes"]
        .as_array()
        .unwrap()
        .iter()
        .any(|note| note.as_str().unwrap().contains("dumpsys netstats failed")));
}

#[test]
fn a_rom_without_iptables_says_so_instead_of_pretending() {
    let (root, module) = fixture("probe-noiptables");
    std::fs::remove_file(root.join("system/bin/iptables")).unwrap();
    std::fs::remove_file(root.join("system/bin/ip6tables")).unwrap();
    let runner = Runner::new(Ok(IP_ADDR.to_string()));
    let value = probe::run_with(&module.fs, &|exe, args, timeout| {
        runner.run(exe, args, timeout)
    });
    assert_eq!(value["firewall"]["available"], false);
    assert!(value["notes"]
        .as_array()
        .unwrap()
        .iter()
        .any(|note| note.as_str().unwrap().contains("firewall (P3)")));
}

#[test]
fn probe_never_fails_when_every_source_is_missing() {
    let root = temp("probe-bare");
    let fs = Sysfs::new(&root);
    let runner = Runner::new(Err("nothing".to_string()));
    let value = probe::run_with(&fs, &|exe, args, timeout| runner.run(exe, args, timeout));
    // Every block reports its own absence and the document is still valid JSON.
    assert_eq!(value["counters"]["supported"], false);
    assert_eq!(value["sockets"]["supported"], false);
    assert_eq!(value["firewall"]["available"], false);
    assert!(!value["notes"].as_array().unwrap().is_empty());
}

#[test]
fn socket_sample_keeps_the_inode_needed_to_find_the_owner_process() {
    let (_root, module) = fixture("probe-sockets");
    let runner = Runner::new(Ok(IP_ADDR.to_string()));
    let value = probe::run_with(&module.fs, &|exe, args, timeout| {
        runner.run(exe, args, timeout)
    });
    let sample: &Vec<Value> = value["sockets"]["sample"].as_array().unwrap();
    assert_eq!(sample[0]["inode"], 22222);
    assert_eq!(sample[0]["uid"], 10123);
    assert_eq!(sample[0]["state"], "ESTABLISHED");
}
