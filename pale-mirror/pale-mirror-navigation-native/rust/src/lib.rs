//! Pure geometry/search kernel. No Minecraft, economy, IO or thread-pool ownership.
#![deny(unsafe_op_in_unsafe_fn)]

/// The Java adapter rejects another packet/semantic ABI before publishing work.
#[unsafe(no_mangle)]
pub extern "C" fn pm_nav_abi_version() -> u32 {
    7
}

pub mod geometry;

mod bridge;
mod frontier;
mod packet;
mod policy;
mod search;
mod world;
